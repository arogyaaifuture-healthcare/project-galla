package app.galla.inventory;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.inventory.RecipeDtos.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultRecipeService implements RecipeService {
  private static final Set<String> TYPES = Set.of("MENU_ITEM", "VARIANT", "MODIFIER");
  private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
  private final RecipeRepository repo; private final InventoryRepository inv; private final AuditLog audit; private final Clock clock;
  DefaultRecipeService(RecipeRepository repo, InventoryRepository inv, AuditLog audit, Clock clock) { this.repo = repo; this.inv = inv; this.audit = audit; this.clock = clock; }
  private static ApiException bad(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }

  private void requireOutlet(UUID t, UUID o) { if (!inv.outletExists(t, o)) throw ApiException.notFound("Outlet"); }
  private RecipeRepository.TargetFacts facts(UUID t, UUID o, String type, UUID id) {
    requireOutlet(t, o);
    if (!TYPES.contains(type)) throw bad("BAD_TARGET", "A recipe can be for a menu item, a variant or a modifier.");
    return repo.target(t, o, type, id).orElseThrow(() -> ApiException.notFound("Menu entry"));
  }

  @Override public List<RecipeTarget> targets(UUID t, UUID o) { requireOutlet(t, o); return repo.targets(t, o); }

  @Override public RecipeView view(UUID t, UUID o, String type, UUID id) {
    var f = facts(t, o, type, id);
    var cur = repo.current(t, o, type, id);
    if (cur.isEmpty()) return new RecipeView(type, id, f.name(), null, false, BigDecimal.ONE, null, List.of(), BigDecimal.ZERO, true, f.price(), null, null);
    var r = cur.get();
    var lines = new ArrayList<RecipeLineView>(); var cost = BigDecimal.ZERO; boolean complete = true;
    for (var l : repo.lines(r.id(), o)) {
      var gross = l.quantityBase().multiply(HUNDRED).divide(HUNDRED.subtract(l.wastagePercent()), 4, RoundingMode.HALF_UP);
      var c = gross.multiply(l.avgCost()).setScale(2, RoundingMode.HALF_UP);
      cost = cost.add(c); complete &= l.avgCostKnown();
      lines.add(new RecipeLineView(l.stockItemId(), l.itemName(), l.baseUnit(), l.unit(), l.quantity(), l.quantityBase(), l.wastagePercent(), gross, l.avgCost(), l.avgCostKnown(), c));
    }
    var pct = f.price() != null && f.price().signum() > 0 && !r.inherit() ? cost.multiply(HUNDRED).divide(f.price(), 1, RoundingMode.HALF_UP) : null;
    return new RecipeView(type, id, f.name(), r.version(), r.inherit(), r.portionFactor(), r.note(), lines, cost, complete, f.price(), pct, r.from());
  }

  @Override @Transactional public RecipeView save(UUID t, UUID user, UUID o, String type, UUID id, RecipeIn in) {
    facts(t, o, type, id);
    boolean inherit = Boolean.TRUE.equals(in.inheritItemRecipe());
    if (inherit && !"VARIANT".equals(type)) throw bad("INHERIT_NOT_ALLOWED", "Only a variant can reuse its menu item's recipe.");
    var in2 = in.lines() == null ? List.<RecipeLineIn>of() : in.lines();
    var seen = new HashSet<UUID>(); var rows = new ArrayList<Object[]>();
    for (var l : in2) {
      if (!seen.add(l.stockItemId())) throw bad("DUPLICATE_INGREDIENT", "Each ingredient can appear once in a recipe. Add the quantities together.");
      var it = inv.item(t, l.stockItemId()).orElseThrow(() -> ApiException.notFound("Stock item"));
      if (!it.trackStock() || !it.active()) throw bad("ITEM_NOT_TRACKED", it.name() + " is not tracked or is switched off, so it cannot go in a recipe.");
      var u = inv.unit(l.unit()).orElseThrow(() -> bad("UNIT_UNKNOWN", "Unknown unit " + l.unit()));
      var base = inv.unit(it.baseUnit()).orElseThrow();
      if ("PACK".equals(u.family()) || !u.family().equals(base.family())) throw bad("UNIT_FAMILY_MISMATCH", it.name() + " is counted in " + it.baseUnit() + ", so " + l.unit() + " cannot be used in a recipe.");
      var qb = l.quantity().multiply(u.factorToBase()).setScale(4, RoundingMode.HALF_UP);
      if (qb.signum() <= 0) throw bad("QUANTITY_TOO_SMALL", "That quantity of " + it.name() + " is too small to count.");
      rows.add(new Object[] {l, qb});
    }
    var old = repo.current(t, o, type, id);
    var now = clock.instant();
    var from = old.map(x -> x.from().plus(1, ChronoUnit.MILLIS)).filter(now::isBefore).orElse(now);
    old.ifPresent(x -> repo.endDate(x.id(), from));
    if (rows.isEmpty() && !inherit) {
      audit.record(AuditEvent.tenantUser(t, user, "RECIPE_REMOVED", "recipe", id, Map.of("targetType", type)));
      return view(t, o, type, id);
    }
    var pf = in.portionFactor() == null ? BigDecimal.ONE : in.portionFactor();
    var rid = repo.insertDraft(t, o, type, id, repo.nextVersion(type, id), from, inherit, pf, in.note() == null || in.note().isBlank() ? null : in.note().trim(), user);
    int n = 1;
    for (var r : rows) { var l = (RecipeLineIn) r[0]; repo.insertLine(rid, n++, l.stockItemId(), l.quantity(), l.unit(), (BigDecimal) r[1], l.wastagePercent() == null ? BigDecimal.ZERO : l.wastagePercent()); }
    repo.activate(rid);
    audit.record(AuditEvent.tenantUser(t, user, "RECIPE_SAVED", "recipe", rid, Map.of("targetType", type, "targetId", id, "lines", rows.size())));
    return view(t, o, type, id);
  }
}
