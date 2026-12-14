package app.galla.inventory;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.inventory.ConsumptionRepository.Skip;
import app.galla.inventory.RecipeDtos.NoRecipeReport;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class DefaultConsumptionService implements ConsumptionService {
  private static final Logger LOG = LoggerFactory.getLogger(DefaultConsumptionService.class);
  private final ConsumptionRepository repo; private final RecipeRepository recipes; private final RecipeUsage usage; private final InventoryRepository inv;
  private final AuditLog audit; private final Clock clock; private final TransactionTemplate nested;

  DefaultConsumptionService(ConsumptionRepository repo, RecipeRepository recipes, InventoryRepository inv, AuditLog audit, Clock clock, PlatformTransactionManager tm) {
    this.repo = repo; this.recipes = recipes; this.inv = inv; this.audit = audit; this.clock = clock; this.usage = new RecipeUsage(recipes);
    this.nested = new TransactionTemplate(tm);
    this.nested.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
  }

  /** Runs in a savepoint so a failure undoes only the stock work. Billing carries on and the failure is recorded. */
  private boolean safely(UUID tenant, UUID bill, String what, Runnable r) {
    try { nested.executeWithoutResult(s -> r.run()); return true; }
    catch (RuntimeException e) {
      LOG.warn("Stock {} failed for bill {}: {}", what, bill, e.toString());
      try { audit.record(AuditEvent.system(tenant, "INVENTORY_CONSUMPTION_FAILED", "bill", bill, Map.of("stage", what, "error", String.valueOf(e.getMessage())))); }
      catch (RuntimeException ignored) { LOG.warn("Could not audit the stock failure for bill {}", bill); }
      return false;
    }
  }

  @Override public void onPaid(UUID tenant, UUID bill, String source) { safely(tenant, bill, "deduction", () -> deduct(tenant, bill, source)); }
  @Override public void onVoid(UUID tenant, UUID bill) { safely(tenant, bill, "void reversal", () -> reverseAll(tenant, bill)); }
  @Override public void onCreditNote(UUID tenant, UUID bill, UUID note) { safely(tenant, bill, "refund restock", () -> restock(tenant, bill, note)); }

  private void deduct(UUID tenant, UUID bill, String source) {
    var f = repo.bill(bill).orElse(null);
    if (f == null || !f.tenant().equals(tenant) || !"PAID".equals(f.status())) return;
    if (repo.consumption(bill).isPresent() || !recipes.outletHasRecipes(f.outlet())) return;
    var total = new TreeMap<UUID, BigDecimal>();
    var skips = new ArrayList<Skip>();
    var covered = BigDecimal.ZERO; var uncovered = BigDecimal.ZERO;
    for (var l : repo.billLines(bill)) {
      var u = usage.of(tenant, f.outlet(), l, l.quantity(), f.billedAt());
      u.items().forEach((k, v) -> total.merge(k, v, BigDecimal::add));
      if (u.skip() == null) covered = covered.add(l.net());
      else { uncovered = uncovered.add(l.net()); skips.add(new Skip(l.menuItemId(), l.variantId(), l.quantity(), l.net(), u.skip())); }
    }
    var now = clock.instant();
    var cid = repo.createConsumption(tenant, f.outlet(), bill, f.businessDate(), source, covered, uncovered, now);
    if (cid == null) return;
    skips.forEach(s -> repo.addSkip(cid, s));
    for (var e : total.entrySet()) {
      var qty = e.getValue().setScale(4, RoundingMode.HALF_UP);
      if (qty.signum() == 0 || !repo.isTracked(tenant, e.getKey())) continue;
      var cost = Costing.outflow(repo.lockLevel(tenant, f.outlet(), e.getKey()));
      repo.sale(tenant, f.outlet(), e.getKey(), qty.negate(), cost.unit(), cost.basis(), now, f.businessDate(), cid, bill, "SALE:" + bill + ":" + e.getKey());
    }
  }

  private void reverseAll(UUID tenant, UUID bill) {
    var f = repo.bill(bill).orElse(null);
    var c = f == null || !f.tenant().equals(tenant) ? null : repo.consumption(bill).orElse(null);
    if (c == null) return;
    var now = clock.instant();
    for (var s : repo.sales(c.id())) {
      var left = s.quantity().subtract(s.reversed());
      if (left.signum() > 0) repo.reversal(tenant, f.outlet(), s.item(), left, s.unitCost(), now, f.businessDate(), s.movementId(), "BILL_VOID", bill, "REV:VOID:" + bill + ":" + s.item());
    }
    repo.setStatus(c.id(), "REVERSED");
  }

  private void restock(UUID tenant, UUID bill, UUID note) {
    var f = repo.bill(bill).orElse(null);
    var c = f == null || !f.tenant().equals(tenant) ? null : repo.consumption(bill).orElse(null);
    if (c == null) return;
    var back = new TreeMap<UUID, BigDecimal>();
    for (var e : repo.restockLines(note).entrySet()) {
      var line = repo.billLine(e.getKey()).orElse(null);
      if (line == null) continue;
      usage.of(tenant, f.outlet(), line, e.getValue(), f.billedAt()).items().forEach((k, v) -> back.merge(k, v, BigDecimal::add));
    }
    if (back.isEmpty()) return;
    var now = clock.instant();
    var sales = new HashMap<UUID, ConsumptionRepository.Sale>();
    repo.sales(c.id()).forEach(s -> sales.put(s.item(), s));
    for (var e : back.entrySet()) {
      var s = sales.get(e.getKey());
      if (s == null) continue;
      var qty = e.getValue().setScale(4, RoundingMode.HALF_UP).min(s.quantity().subtract(s.reversed()));
      if (qty.signum() > 0) repo.reversal(tenant, f.outlet(), s.item(), qty, s.unitCost(), now, f.businessDate(), s.movementId(), "CREDIT_NOTE", note, "REV:CN:" + note + ":" + s.item());
    }
    boolean all = repo.sales(c.id()).stream().allMatch(s -> s.quantity().compareTo(s.reversed()) <= 0);
    repo.setStatus(c.id(), all ? "REVERSED" : "PARTIALLY_REVERSED");
  }

  @Override public int retryMissing(UUID tenant, UUID outlet) {
    if (!inv.outletExists(tenant, outlet)) throw ApiException.notFound("Outlet");
    int done = 0;
    for (var b : repo.paidBillsWithoutConsumption(tenant, outlet, 200)) if (safely(tenant, b, "retry", () -> deduct(tenant, b, "BILL_PAID")) && repo.consumption(b).isPresent()) done++;
    return done;
  }

  @Override public NoRecipeReport noRecipe(UUID tenant, UUID outlet, LocalDate from, LocalDate to) {
    if (!inv.outletExists(tenant, outlet)) throw ApiException.notFound("Outlet");
    if (from.isAfter(to) || from.plusDays(92).isBefore(to)) throw new ApiException(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY, "BAD_RANGE", "Pick a start date on or before the end date, within 3 months.");
    return new NoRecipeReport(from, to, recipes.coveragePercent(tenant, outlet, from, to), recipes.noRecipe(tenant, outlet, from, to));
  }
}
