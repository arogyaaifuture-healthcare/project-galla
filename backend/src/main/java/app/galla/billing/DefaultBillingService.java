package app.galla.billing;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.billing.BillCalculator.*;
import app.galla.billing.BillingDtos.*;
import app.galla.billing.BillingRepository.*;
import app.galla.common.ApiException;
import app.galla.common.Money;
import app.galla.override.OverrideService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Bill preview/generation (plan 5.3-5.8). All arithmetic is in BillCalculator; this class loads inputs, numbers the bill and stores it. */
@Service
class DefaultBillingService implements BillingService {
  private final BillingRepository repo; private final OverrideService override; private final AuditLog audit; private final Clock clock; private final app.galla.reporting.DayCloseGuard dayClose;
  DefaultBillingService(BillingRepository repo, OverrideService override, AuditLog audit, Clock clock, app.galla.reporting.DayCloseGuard dayClose) { this.repo = repo; this.override = override; this.audit = audit; this.clock = clock; this.dayClose = dayClose; }

  private static ApiException unprocessable(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }

  static String fiscalYear(LocalDate d, int m) { return BillNumbers.fiscalYear(d, m); }
  static String billNumber(String series, String fy, int seq) { return BillNumbers.billNumber(series, fy, seq); }

  private record Computed(Settings settings, List<Billable> items, Result result, Discount discount, String discountReason) {}

  private Computed compute(UUID t, OrderRow order, BillIn in) {
    var settings = repo.settings(t, order.outletId()).orElseThrow(() -> ApiException.notFound("Outlet"));
    var all = repo.billable(t, order.id());
    List<Billable> items;
    if (in.orderItemIds() == null || in.orderItemIds().isEmpty()) items = all;
    else {
      var wanted = new HashSet<>(in.orderItemIds());
      if (wanted.size() != in.orderItemIds().size()) throw unprocessable("ITEM_DUPLICATE", "A line was chosen twice");
      items = all.stream().filter(b -> wanted.contains(b.id())).toList();
      if (items.size() != wanted.size()) throw ApiException.conflict("ITEM_NOT_BILLABLE", "One of the chosen lines is already billed, cancelled or not in this order");
    }
    if (items.isEmpty()) throw ApiException.conflict("NO_ITEMS_TO_BILL", "There is nothing left to bill on this order");

    var cache = new HashMap<UUID, List<TaxComponent>>();
    var lines = new ArrayList<Line>(); int idx = 0;
    for (var b : items) {
      var comps = b.taxProfileId() == null ? List.<TaxComponent>of() : cache.computeIfAbsent(b.taxProfileId(), p -> repo.taxComponents(t, p));
      lines.add(new Line(String.format("%05d", idx++), b.id(), b.name(), b.quantity(), b.unitPrice(), comps));
    }
    Discount discount = null; String reason = null;
    if (in.discountType() != null || in.discountValue() != null) {
      if (in.discountType() == null || in.discountValue() == null) throw unprocessable("DISCOUNT_INCOMPLETE", "Choose a discount type and value");
      discount = new Discount(DiscountKind.valueOf(in.discountType()), new BigDecimal(in.discountValue()));
      reason = in.discountReason() == null ? "" : in.discountReason().trim();
      if (reason.isEmpty()) throw unprocessable("DISCOUNT_REASON_REQUIRED", "A reason is required for any discount");
    }
    var scComps = settings.serviceTaxProfileId() == null ? List.<TaxComponent>of() : repo.taxComponents(t, settings.serviceTaxProfileId());
    var options = new Options(settings.pricesIncludeTax(), "NONE".equals(settings.roundOffMode()) ? RoundOff.NONE : RoundOff.NEAREST_1, discount,
        settings.serviceChargePercent(), scComps, BigDecimal.ZERO, List.of(), List.of());
    return new Computed(settings, items, BillCalculator.calculate(lines, options), discount, reason);
  }

  private static BillLineView view(BillLine l) {
    return new BillLineView(l.lineNo(), l.type(), l.orderItemId(), l.name(), l.quantity().stripTrailingZeros().toPlainString(), Money.round(l.unitPrice()).toPlainString(), Money.round(l.gross()).toPlainString(),
        Money.round(l.discount()).toPlainString(), Money.round(l.taxable()).toPlainString(), Money.round(l.tax()).toPlainString(), Money.round(l.total()).toPlainString(), null,
        l.taxParts().stream().map(p -> new TaxPartView(p.name(), p.rate().stripTrailingZeros().toPlainString(), Money.round(p.amount()).toPlainString())).toList());
  }
  private static List<TaxPartView> summary(List<BillLine> lines) {
    var sum = new TreeMap<String, BigDecimal[]>();
    for (var l : lines) for (var p : l.taxParts()) sum.merge(p.name() + "|" + p.rate().stripTrailingZeros().toPlainString(), new BigDecimal[] {p.rate(), p.amount()}, (a, c) -> new BigDecimal[] {a[0], a[1].add(c[1])});
    var out = new ArrayList<TaxPartView>();
    for (var e : sum.entrySet()) out.add(new TaxPartView(e.getKey().substring(0, e.getKey().lastIndexOf('|')), e.getValue()[0].stripTrailingZeros().toPlainString(), Money.round(e.getValue()[1]).toPlainString()));
    return out;
  }
  private static BigDecimal serviceCharge(Result r) { return r.lines().stream().filter(l -> "SERVICE_CHARGE".equals(l.type())).map(BillLine::gross).reduce(Money.ZERO, BigDecimal::add); }

  @Override public BillPreview preview(UUID t, UUID orderId, BillIn in) {
    var order = repo.order(t, orderId).orElseThrow(() -> ApiException.notFound("Order"));
    requireBillable(order);
    var c = compute(t, order, in); var r = c.result();
    return new BillPreview(c.settings().pricesIncludeTax(), m(r.subtotal()), m(r.discountTotal()), m(serviceCharge(r)), m(r.taxTotal()), m(r.totalBeforeRoundOff()), m(r.roundOff()), m(r.grandTotal()),
        r.lines().stream().map(DefaultBillingService::view).toList(), summary(r.lines()));
  }
  private static String m(BigDecimal v) { return Money.round(v).toPlainString(); }
  private static void requireBillable(OrderRow o) {
    if (!"OPEN".equals(o.status()) && !"BILLED".equals(o.status())) throw ApiException.conflict("ORDER_CLOSED", "This order is " + o.status().toLowerCase() + " and cannot be billed");
  }

  @Override @Transactional public BillView generate(UUID t, UUID user, String role, UUID orderId, BillIn in, String token) {
    var order = repo.lockOrder(t, orderId).orElseThrow(() -> ApiException.notFound("Order"));
    requireBillable(order);
    dayClose.requireOrderDayOpen(t, orderId);
    var c = compute(t, order, in); var r = c.result();
    UUID approver = null;
    if (c.discount() != null && "CASHIER".equals(role)) {
      var limit = c.settings().cashierDiscountLimitPercent() == null ? BigDecimal.ZERO : c.settings().cashierDiscountLimitPercent();
      var effective = r.subtotal().signum() == 0 ? BigDecimal.ZERO : r.discountTotal().multiply(BigDecimal.valueOf(100)).divide(r.subtotal(), 6, RoundingMode.HALF_UP);
      if (effective.compareTo(limit) > 0) approver = override.approve(t, user, role, order.outletId(), token);
    }
    var s = c.settings();
    var local = clock.instant().atZone(java.time.ZoneId.of(s.timezone())).toLocalDate();
    var fy = fiscalYear(local, s.fiscalYearStartMonth());
    int seq = repo.nextBillSeq(order.outletId(), "B", fy);           // inside this transaction: a rollback also rolls the counter back, so numbers have no gaps
    var paidNow = r.grandTotal().signum() == 0;
    var billId = repo.insertBill(t, new NewBill(order.outletId(), orderId, fy, seq, billNumber("B", fy, seq), s.pricesIncludeTax(), r.subtotal(), c.discount() == null ? null : c.discount().kind().name(),
        c.discount() == null ? null : c.discount().value(), r.discountTotal(), c.discountReason() == null || c.discountReason().isEmpty() ? null : c.discountReason(), serviceCharge(r), r.taxTotal(),
        r.totalBeforeRoundOff(), r.roundOff(), r.grandTotal(), blank(in.customerName()), blank(in.customerPhone()), user, paidNow));
    for (var l : r.lines()) repo.insertLine(t, billId, l);
    OrderStatus.recompute(repo, t, orderId);
    var number = billNumber("B", fy, seq);
    audit.record(AuditEvent.tenantUser(t, user, "BILL_GENERATED", "bill", billId, Map.of("billNumber", number, "grandTotal", m(r.grandTotal()))));
    if (c.discount() != null) audit.record(AuditEvent.tenantUser(t, user, "DISCOUNT_APPLIED", "bill", billId,
        Map.of("type", c.discount().kind().name(), "value", c.discount().value().toPlainString(), "amount", m(r.discountTotal()), "reason", c.discountReason(), "approvedBy", Objects.toString(approver, ""))));
    return repo.bill(t, billId).orElseThrow();
  }
  private static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }

  @Override public BillView get(UUID t, UUID bill) { return repo.bill(t, bill).orElseThrow(() -> ApiException.notFound("Bill")); }
  @Override public List<BillView> forOrder(UUID t, UUID order) {
    if (repo.order(t, order).isEmpty()) throw ApiException.notFound("Order");
    return repo.billsForOrder(t, order);
  }

  @Override @Transactional public BillView voidBill(UUID t, UUID user, String role, UUID billId, String reason) {
    var bill = repo.lockBill(t, billId).orElseThrow(() -> ApiException.notFound("Bill"));
    if ("VOID".equals(bill.status())) throw ApiException.conflict("BILL_ALREADY_VOID", "This bill is already void");
    var paid = repo.paidSoFar(t, billId);
    boolean hadPayments = "PAID".equals(bill.status()) || paid.signum() > 0;
    if (hadPayments && !"OWNER".equals(role)) throw new ApiException(HttpStatus.FORBIDDEN, "OWNER_ONLY", "Only the owner can void a bill that has payments");
    if (!"OWNER".equals(role) && !"MANAGER".equals(role)) throw new ApiException(HttpStatus.FORBIDDEN, "MANAGER_ONLY", "Only a manager or the owner can void a bill");
    if (hadPayments) repo.refundPayments(t, billId);
    repo.voidBill(t, billId, user, reason.trim());
    OrderStatus.recompute(repo, t, bill.orderId());
    audit.record(AuditEvent.tenantUser(t, user, "BILL_VOIDED", "bill", billId, Map.of("billNumber", bill.billNumber(), "reason", reason.trim(), "hadPayments", hadPayments)));
    return repo.bill(t, billId).orElseThrow();
  }
}
