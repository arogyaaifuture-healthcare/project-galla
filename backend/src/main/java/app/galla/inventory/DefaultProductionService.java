package app.galla.inventory;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.common.BusinessDate;
import app.galla.inventory.StockOpsDtos.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultProductionService implements ProductionService {
  private final ProductionRepository repo; private final InventoryRepository inv; private final AuditLog audit; private final Clock clock;
  DefaultProductionService(ProductionRepository repo, InventoryRepository inv, AuditLog audit, Clock clock) { this.repo = repo; this.inv = inv; this.audit = audit; this.clock = clock; }

  @Override public List<PrepItemView> prepItems(UUID t) { return repo.prepItems(t); }

  private PrepItemView one(UUID t, UUID item) { return repo.prepItems(t).stream().filter(p -> p.id().equals(item)).findFirst().orElseThrow(() -> ApiException.notFound("Prep item")); }

  @Override @Transactional public PrepItemView saveRecipe(UUID t, UUID user, UUID prep, PrepRecipeIn in) {
    var item = StockLedger.trackedItem(inv, t, prep);
    if (!repo.isPrepItem(t, prep)) throw StockLedger.bad("NOT_A_PREP_ITEM", item.name() + " is not a prep item. Add it as a stock item of kind Prep first.");
    var yield = StockLedger.toBase(inv, item, in.yieldQuantity(), in.yieldUnit());
    var seen = new HashSet<UUID>(); var rows = new ArrayList<Object[]>();
    for (var l : in.lines()) {
      if (!seen.add(l.stockItemId())) throw StockLedger.bad("DUPLICATE_INGREDIENT", "Each ingredient can appear once in a recipe. Add the quantities together.");
      var ing = StockLedger.trackedItem(inv, t, l.stockItemId());
      var u = inv.unit(l.unit()).orElseThrow(() -> StockLedger.bad("UNIT_UNKNOWN", "Unknown unit " + l.unit()));
      var base = inv.unit(ing.baseUnit()).orElseThrow();
      if ("PACK".equals(u.family()) || !u.family().equals(base.family())) throw StockLedger.bad("UNIT_FAMILY_MISMATCH", ing.name() + " is counted in " + ing.baseUnit() + ", so " + l.unit() + " cannot be used in a recipe.");
      var qb = l.quantity().multiply(u.factorToBase()).setScale(4, RoundingMode.HALF_UP);
      if (qb.signum() <= 0) throw StockLedger.bad("QUANTITY_TOO_SMALL", "That quantity of " + ing.name() + " is too small to count.");
      rows.add(new Object[] {l, qb, ing});
    }
    for (var r : rows) if (repo.isPrepItem(t, ((PrepLineIn) r[0]).stockItemId())) throw StockLedger.bad("PREP_NESTING_NOT_ALLOWED", "A prep recipe can only use raw or retail items, not another prep item.");
    var old = repo.current(t, prep); var now = clock.instant();
    var from = old.map(o -> o.from().plus(1, ChronoUnit.MILLIS)).filter(now::isBefore).orElse(now);
    old.ifPresent(o -> repo.endDate(o.id(), from));
    var rid = repo.insertDraft(t, prep, repo.nextVersion(prep), from, yield, user);
    int n = 1;
    for (var r : rows) { var l = (PrepLineIn) r[0]; repo.insertLine(rid, n++, l.stockItemId(), l.quantity(), l.unit(), (BigDecimal) r[1]); }
    repo.activate(rid);
    audit.record(AuditEvent.tenantUser(t, user, "PREP_RECIPE_SAVED", "stock_item", prep, Map.of("lines", rows.size(), "yield", yield.toPlainString())));
    return one(t, prep);
  }

  @Override @Transactional public ProductionRow produce(UUID t, UUID user, ProduceIn in) {
    if (!inv.outletExists(t, in.outletId())) throw ApiException.notFound("Outlet");
    var prep = StockLedger.trackedItem(inv, t, in.prepItemId());
    var recipe = repo.current(t, prep.id()).orElseThrow(() -> ApiException.conflict("NO_PREP_RECIPE", prep.name() + " has no recipe yet. Save its recipe first."));
    BigDecimal output;
    if (in.actualOutput() != null) {
      if (in.actualUnit() == null || in.actualUnit().isBlank()) throw StockLedger.bad("UNIT_REQUIRED", "Say the unit of the quantity you actually made.");
      output = StockLedger.toBase(inv, prep, in.actualOutput(), in.actualUnit());
    } else output = recipe.yieldBase().multiply(in.batches()).setScale(4, RoundingMode.HALF_UP);
    if (output.signum() <= 0) throw StockLedger.bad("QUANTITY_TOO_SMALL", "That is too little to record.");
    var runId = UUID.randomUUID();
    var number = inv.nextNumber(in.outletId(), "PRD");
    var total = BigDecimal.ZERO;
    for (var l : repo.lines(recipe.id())) {
      var ing = StockLedger.trackedItem(inv, t, l.stockItemId());
      var need = l.quantityBase().multiply(in.batches()).setScale(4, RoundingMode.HALF_UP);
      var lv = inv.lockLevel(t, in.outletId(), ing.id());
      var cost = Costing.outflow(lv);
      if ("UNKNOWN".equals(cost.basis())) throw ApiException.conflict("COST_UNKNOWN", ing.name() + " has no known price yet, so the cost of " + prep.name() + " cannot be worked out. Record a purchase or opening stock for it first.");
      StockLedger.append(inv, clock, t, user, in.outletId(), ing.id(), "PRODUCTION_CONSUME", need.negate(), cost.basis(), cost.unit(), number, "PRODUCTION", runId, "PRD:" + runId + ":" + ing.id());
      total = total.add(need.multiply(cost.unit()));
    }
    var unitCost = total.divide(output, 6, RoundingMode.HALF_UP);
    inv.lockLevel(t, in.outletId(), prep.id());
    StockLedger.append(inv, clock, t, user, in.outletId(), prep.id(), "PRODUCTION_OUTPUT", output, "ACTUAL", unitCost, number, "PRODUCTION", runId, "PRD:" + runId + ":OUT");
    var clk = inv.clock(t, in.outletId()); var now = clock.instant();
    repo.insertRun(runId, t, in.outletId(), number, prep.id(), recipe.id(), in.batches(), output, now, BusinessDate.of(now, clk.timezone(), clk.dayStartHour()), user);
    audit.record(AuditEvent.tenantUser(t, user, "PREP_PRODUCED", "stock_item", prep.id(), Map.of("number", number, "output", output.toPlainString(), "outlet", in.outletId().toString())));
    return repo.run(t, runId).orElseThrow();
  }

  @Override public List<ProductionRow> runs(UUID t, UUID outlet) {
    if (!inv.outletExists(t, outlet)) throw ApiException.notFound("Outlet");
    return repo.runs(t, outlet, 100);
  }
}
