package app.galla.inventory;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.common.BusinessDate;
import app.galla.inventory.CountDtos.*;
import app.galla.inventory.InventoryRepository.Movement;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultCountService implements CountService {
  private final CountRepository repo; private final InventoryRepository inv; private final AuditLog audit; private final Clock clock;
  DefaultCountService(CountRepository repo, InventoryRepository inv, AuditLog audit, Clock clock) { this.repo = repo; this.inv = inv; this.audit = audit; this.clock = clock; }
  private static ApiException bad(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }
  private void outlet(UUID t, UUID o) { if (!inv.outletExists(t, o)) throw ApiException.notFound("Outlet"); }
  private CountRepository.Head head(UUID t, UUID id, boolean lock) { return repo.head(t, id, lock).orElseThrow(() -> ApiException.notFound("Stock count")); }

  @Override @Transactional public CountView start(UUID t, UUID user, CountIn in) {
    outlet(t, in.outletId());
    if ("CATEGORY".equals(in.scope()) && (in.categoryId() == null || !repo.categoryExists(t, in.categoryId()))) throw bad("CATEGORY_REQUIRED", "Choose a category to count.");
    var ids = in.itemIds() == null ? List.<UUID>of() : in.itemIds();
    if ("SELECTED".equals(in.scope()) && ids.isEmpty()) throw bad("ITEMS_REQUIRED", "Choose the items to count.");
    var id = UUID.randomUUID(); var now = clock.instant();
    repo.insertCount(id, t, in.outletId(), inv.nextNumber(in.outletId(), "CNT"), in.scope(), "CATEGORY".equals(in.scope()) ? in.categoryId() : null, in.blind(), user, now);
    int n = repo.freeze(id, t, in.outletId(), in.scope(), in.categoryId(), ids);
    if (n == 0) throw bad("NO_ITEMS", "There are no stock items to count for that choice.");
    audit.record(AuditEvent.tenantUser(t, user, "STOCK_COUNT_STARTED", "stock_count", id, Map.of("scope", in.scope(), "items", n)));
    return get(t, id);
  }
  @Override public List<CountRow> list(UUID t, UUID o) { outlet(t, o); return repo.counts(t, o, 100); }

  @Override public CountView get(UUID t, UUID id) {
    var h = head(t, id, false); var lines = repo.lines(t, id, h.outletId(), h.startedAt());
    boolean hide = h.blind() && "IN_PROGRESS".equals(h.status());
    int counted = (int) lines.stream().filter(l -> l.countedQty() != null).count();
    var total = lines.stream().map(l -> l.varianceValue() == null ? BigDecimal.ZERO : l.varianceValue()).reduce(BigDecimal.ZERO, BigDecimal::add);
    var shown = hide ? lines.stream().map(l -> new CountLineView(l.stockItemId(), l.itemName(), l.baseUnit(), l.categoryName(), null, null, l.countedQty(), null, null, null, l.note())).toList() : lines;
    return new CountView(h.id(), h.outletId(), h.number(), h.status(), h.scope(), h.blind(), h.startedAt(), h.submittedAt(), h.approvedAt(), lines.size(), counted, hide ? null : total, shown);
  }

  @Override @Transactional public CountView saveLines(UUID t, UUID user, UUID id, CountLinesIn in) {
    var h = head(t, id, true);
    if (!"IN_PROGRESS".equals(h.status())) throw ApiException.conflict("COUNT_NOT_OPEN", "This count is already " + h.status().toLowerCase() + ".");
    for (var l : in.lines()) {
      BigDecimal base = null;
      if (l.quantity() != null) {
        var it = inv.item(t, l.stockItemId()).orElseThrow(() -> ApiException.notFound("Stock item"));
        var u = inv.unit(l.unit() == null || l.unit().isBlank() ? it.baseUnit() : l.unit()).orElseThrow(() -> bad("UNIT_UNKNOWN", "Unknown unit " + l.unit()));
        var b = inv.unit(it.baseUnit()).orElseThrow(); BigDecimal factor;
        if ("PACK".equals(u.family())) { if (!u.code().equals(it.purchaseUnit())) throw bad("UNIT_FAMILY_MISMATCH", it.name() + " is not bought in " + u.code() + "."); factor = it.purchaseToBase(); }
        else { if (!u.family().equals(b.family())) throw bad("UNIT_FAMILY_MISMATCH", it.name() + " is counted in " + it.baseUnit() + ", so " + u.code() + " cannot be used."); factor = u.factorToBase(); }
        base = l.quantity().multiply(factor).setScale(4, RoundingMode.HALF_UP);
      }
      if (repo.setCounted(id, l.stockItemId(), base, l.note() == null || l.note().isBlank() ? null : l.note().trim()) == 0) throw new ApiException(HttpStatus.NOT_FOUND, "NOT_ON_COUNT", "That item is not on this count.");
    }
    return get(t, id);
  }

  @Override @Transactional public CountView submit(UUID t, UUID user, UUID id) {
    var h = head(t, id, true);
    if (!"IN_PROGRESS".equals(h.status())) throw ApiException.conflict("COUNT_NOT_OPEN", "This count is already " + h.status().toLowerCase() + ".");
    if (repo.lines(t, id, h.outletId(), h.startedAt()).stream().noneMatch(l -> l.countedQty() != null)) throw bad("NOTHING_COUNTED", "Enter at least one counted quantity first.");
    repo.markSubmitted(id, user, clock.instant());
    audit.record(AuditEvent.tenantUser(t, user, "STOCK_COUNT_SUBMITTED", "stock_count", id, Map.of("number", h.number())));
    return get(t, id);
  }

  @Override @Transactional public CountView approve(UUID t, UUID user, UUID id) {
    var h = head(t, id, true);
    if (!"SUBMITTED".equals(h.status())) throw ApiException.conflict("COUNT_NOT_SUBMITTED", "Only a submitted count can be approved.");
    if (user.equals(h.submittedBy())) throw ApiException.conflict("COUNT_FOUR_EYES", "Someone else must approve a count you submitted.");
    var now = clock.instant(); var clk = inv.clock(t, h.outletId()); var date = BusinessDate.of(now, clk.timezone(), clk.dayStartHour()); int posted = 0;
    try {
      for (var l : repo.lines(t, id, h.outletId(), h.startedAt()).stream().filter(x -> x.varianceQty() != null && x.varianceQty().signum() != 0).sorted(Comparator.comparing(CountLineView::stockItemId)).toList()) {
        var lv = inv.lockLevel(t, h.outletId(), l.stockItemId());
        BigDecimal cost; String basis;
        if (l.varianceQty().signum() > 0) { cost = lv.avgCost(); basis = "AVERAGE"; }       // found stock enters at the current average: a count never invents a price
        else { var c = Costing.outflow(lv); cost = c.unit(); basis = c.basis(); }
        inv.insertMovement(new Movement(UUID.randomUUID(), t, h.outletId(), l.stockItemId(), "COUNT_VARIANCE", l.varianceQty(), cost, basis, now, date, user, "COUNT", "Count " + h.number(), "COUNT", id, "CNT:" + id + ":" + l.stockItemId()));
        posted++;
      }
    } catch (DataIntegrityViolationException e) {
      var m = String.valueOf(e.getMostSpecificCause().getMessage());
      if (m.contains("NEGATIVE_STOCK_BLOCKED")) throw ApiException.conflict("NEGATIVE_STOCK_BLOCKED", "Approving would take some stock below zero, and this outlet does not allow that.");
      if (m.contains("COST_BASIS_MISMATCH")) throw ApiException.conflict("STOCK_CHANGED", "Stock changed while you were saving. Please try again.");
      throw e;
    }
    repo.markApproved(id, user, now);
    audit.record(AuditEvent.tenantUser(t, user, "STOCK_COUNT_APPROVED", "stock_count", id, Map.of("number", h.number(), "corrections", posted)));
    return get(t, id);
  }

  @Override @Transactional public CountView cancel(UUID t, UUID user, UUID id) {
    var h = head(t, id, true);
    if (!Set.of("IN_PROGRESS", "SUBMITTED").contains(h.status())) throw ApiException.conflict("COUNT_CLOSED", "This count is already " + h.status().toLowerCase() + ".");
    repo.markCancelled(id);
    audit.record(AuditEvent.tenantUser(t, user, "STOCK_COUNT_CANCELLED", "stock_count", id, Map.of("number", h.number())));
    return get(t, id);
  }

  private void range(UUID t, UUID o, LocalDate from, LocalDate to) {
    outlet(t, o);
    if (from.isAfter(to) || from.plusDays(366).isBefore(to)) throw bad("BAD_RANGE", "Pick a start date on or before the end date, within one year.");
  }
  @Override public List<WastageRow> wastage(UUID t, UUID o, LocalDate f, LocalDate e) { range(t, o, f, e); return repo.wastage(t, o, f, e); }
  @Override public List<PurchaseRow> purchases(UUID t, UUID o, LocalDate f, LocalDate e) { range(t, o, f, e); return repo.purchases(t, o, f, e); }
  @Override public List<ConsumptionRow> consumption(UUID t, UUID o, LocalDate f, LocalDate e) { range(t, o, f, e); return repo.consumption(t, o, f, e); }
  @Override public List<DeadStockRow> deadStock(UUID t, UUID o, int days) {
    outlet(t, o); if (days < 7 || days > 365) throw bad("BAD_DAYS", "Choose between 7 and 365 days.");
    return repo.deadStock(t, o, days, clock.instant().truncatedTo(ChronoUnit.SECONDS));
  }
}
