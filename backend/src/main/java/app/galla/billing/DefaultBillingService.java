package app.galla.billing;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.billing.BillCalculator.*;
import app.galla.billing.BillingDtos.*;
import app.galla.billing.BillingRepository.*;
import app.galla.common.ApiException;
import app.galla.common.Money;
import app.galla.coupons.CouponRedeemer;
import app.galla.policy.PolicyService;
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
  private final BillingRepository repo; private final OverrideService override; private final AuditLog audit; private final Clock clock; private final app.galla.reporting.DayCloseGuard dayClose; private final app.galla.creditnotes.CreditNoteRepository creditNotes;
  private final CouponRedeemer coupons; private final PolicyService policy;
  private final org.springframework.context.ApplicationEventPublisher events; private final app.galla.common.DeliveryCharges delivery;
  DefaultBillingService(BillingRepository repo, OverrideService override, AuditLog audit, org.springframework.context.ApplicationEventPublisher events, Clock clock, app.galla.reporting.DayCloseGuard dayClose, CouponRedeemer coupons, PolicyService policy, app.galla.creditnotes.CreditNoteRepository creditNotes, app.galla.common.DeliveryCharges delivery) {
    this.creditNotes = creditNotes; this.delivery = delivery;
    this.repo = repo; this.override = override; this.audit = audit; this.events = events; this.clock = clock; this.dayClose = dayClose; this.coupons = coupons; this.policy = policy;
  }

  private static ApiException unprocessable(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }

  static String fiscalYear(LocalDate d, int m) { return BillNumbers.fiscalYear(d, m); }
  static String billNumber(String series, String fy, int seq) { return BillNumbers.billNumber(series, fy, seq); }

  /** {@code manual} is true only for a discount the cashier typed: coupons and complimentary bills are not held to the cashier's discount limit. */
  private record Computed(Settings settings, List<Billable> items, Result result, Discount discount, String discountReason, boolean manual, CouponRedeemer.Applied coupon, boolean complimentary, String ncReason, BigDecimal ncLiability, String packagingKind) {}

  private Computed compute(UUID t, UUID user, OrderRow order, BillIn in, boolean forReal) {
    var settings = repo.settings(t, order.outletId()).orElseThrow(() -> ApiException.notFound("Outlet"));
    var all = repo.billable(t, order.id());
    List<Billable> items;
    if (in.orderItemIds() == null || in.orderItemIds().isEmpty()) items = all;
    else {
      var wanted = new HashSet<>(in.orderItemIds());
      if (wanted.size() != in.orderItemIds().size()) throw unprocessable("ITEM_DUPLICATE", "A line was chosen twice");
      var headers = all.stream().filter(b -> "HEADER".equals(b.comboRole()) && wanted.contains(b.id())).map(Billable::id).collect(java.util.stream.Collectors.toSet());
      for (var b : all) if (b.comboParent() != null && headers.contains(b.comboParent())) wanted.add(b.id());       // billing a combo bills all of it
      if (all.stream().anyMatch(b -> b.comboParent() != null && in.orderItemIds().contains(b.id()) && !headers.contains(b.comboParent()))) throw ApiException.conflict("COMBO_BILLED_WHOLE", "A combo is billed as a whole. Choose the combo line, not its parts.");
      items = all.stream().filter(b -> wanted.contains(b.id())).toList();
      if (items.size() != wanted.size()) throw ApiException.conflict("ITEM_NOT_BILLABLE", "One of the chosen lines is already billed, cancelled or not in this order");
    }
    if (items.isEmpty()) throw ApiException.conflict("NO_ITEMS_TO_BILL", "There is nothing left to bill on this order");

    var cache = new HashMap<UUID, List<TaxComponent>>();
    var lines = new ArrayList<Line>(); int idx = 0;
    for (var b : items) {
      if ("HEADER".equals(b.comboRole())) continue;           // the combo's own line has no price: its components carry the money
      var comps = b.taxProfileId() == null ? List.<TaxComponent>of() : cache.computeIfAbsent(b.taxProfileId(), p -> repo.taxComponents(t, p));
      var component = "COMPONENT".equals(b.comboRole());      // quantity 1 at the allocated amount, so round2(qty x price) is exactly the share of the combo price
      lines.add(new Line(String.format("%05d", idx++), b.id(), b.name(), component ? BigDecimal.ONE : b.quantity(), component ? b.fixedAmount() : b.unitPrice(), comps));
    }
    if (lines.isEmpty()) throw ApiException.conflict("NO_ITEMS_TO_BILL", "There is nothing left to bill on this order");
    boolean nc = Boolean.TRUE.equals(in.complimentary());
    boolean hasManual = in.discountType() != null || in.discountValue() != null;
    var scComps = settings.serviceTaxProfileId() == null ? List.<TaxComponent>of() : repo.taxComponents(t, settings.serviceTaxProfileId());
    var round = "NONE".equals(settings.roundOffMode()) ? RoundOff.NONE : RoundOff.NEAREST_1;
    Discount discount = null; String reason = null; boolean manual = false; CouponRedeemer.Applied coupon = null; String ncReason = null; BigDecimal ncLiability = Money.ZERO;
    BigDecimal serviceCharge = settings.serviceChargePercent();
    if (nc) {
      if (hasManual) throw unprocessable("NC_NO_DISCOUNT", "A complimentary bill is already free. Remove the discount.");
      if (in.couponCode() != null && !in.couponCode().isBlank()) throw unprocessable("COUPON_NC_BILL", "A complimentary bill cannot take a coupon");
      ncReason = in.ncReasonCode() == null ? "" : in.ncReasonCode().trim();
      if (ncReason.isEmpty()) throw unprocessable("NC_REASON_REQUIRED", "Choose why this bill is complimentary");
      if (!policy.isActiveReason(t, "NC", ncReason)) throw unprocessable("REASON_INVALID", "Pick a reason from the list.");
      discount = new Discount(DiscountKind.PERCENT, BigDecimal.valueOf(100)); reason = "NC: " + ncReason; serviceCharge = BigDecimal.ZERO;   // free means free: no service charge either
      if ("TAX_ON_LIST_PRICE".equals(settings.ncTaxMode())) {      // the tax the restaurant bears: what the same items would have carried with no discount and no service charge
        var list = BillCalculator.calculate(lines, new Options(settings.pricesIncludeTax(), RoundOff.NONE, null, BigDecimal.ZERO, List.of(), BigDecimal.ZERO, List.of(), List.of()));
        ncLiability = Money.round(list.taxTotal());
      }
    } else if (hasManual) {
      if (in.discountType() == null || in.discountValue() == null) throw unprocessable("DISCOUNT_INCOMPLETE", "Choose a discount type and value");
      discount = new Discount(DiscountKind.valueOf(in.discountType()), new BigDecimal(in.discountValue()));
      reason = in.discountReason() == null ? "" : in.discountReason().trim();
      if (reason.isEmpty()) throw unprocessable("DISCOUNT_REASON_REQUIRED", "A reason is required for any discount");
      manual = true;
    }
    if (!nc && in.couponCode() != null && !in.couponCode().isBlank()) {
      var plain = BillCalculator.calculate(lines, new Options(settings.pricesIncludeTax(), round, null, serviceCharge, scComps, BigDecimal.ZERO, List.of(), List.of()));
      var zone = java.time.ZoneId.of(settings.timezone());
      coupon = coupons.evaluate(t, new CouponRedeemer.Request(user, order.outletId(), in.couponCode(), order.orderType(), plain.subtotal(), order.customerId(), in.customerPhone(), in.customerName(), hasManual, false,
          clock.instant(), zone, order.businessDate(), forReal));
      discount = new Discount(DiscountKind.AMOUNT, coupon.amount()); reason = "Coupon " + coupon.code();
    }
    var extras = new ArrayList<Charge>(); String packKind = null;
    if (!nc && !"NONE".equals(settings.packagingMode()) && settings.packagingTypes().contains(order.orderType())) {      // packaging (plan 25.6): never discounted, never in the service-charge base
      BigDecimal amount = BigDecimal.ZERO;
      if ("FLAT_PER_ORDER".equals(settings.packagingMode())) { if (!repo.flatPackagingBilled(t, order.id())) { amount = settings.packagingFlat(); packKind = "FLAT"; } }
      else {
        for (var b : items) if (!"COMPONENT".equals(b.comboRole())) amount = amount.add(Money.round(b.packaging().multiply(b.quantity())));      // a combo's own value counts, its parts' do not
        packKind = "PER_ITEM";
      }
      if (amount.signum() > 0) {
        var pc = settings.packagingTaxProfileId() == null ? List.<TaxComponent>of() : repo.taxComponents(t, settings.packagingTaxProfileId());
        extras.add(new Charge("PACKAGING_CHARGE", "Packaging charge", Money.round(amount), pc));
      } else packKind = null;
    }
    BigDecimal deliveryAmount = BigDecimal.ZERO; List<TaxComponent> deliveryComps = List.of();
    if (!nc && "DELIVERY".equals(order.orderType())) {      // delivery charge (plan 20.2): worked out on what is left after discount; never discounted, not in the service-charge base
      var pre = BillCalculator.calculate(lines, new Options(settings.pricesIncludeTax(), round, discount, serviceCharge, scComps, BigDecimal.ZERO, List.of(), extras));
      var applied = delivery.forOrder(t, order.id(), pre.subtotal().subtract(pre.discountTotal()));
      if (applied.isPresent()) { deliveryAmount = applied.get().amount(); if (applied.get().taxProfileId() != null) deliveryComps = repo.taxComponents(t, applied.get().taxProfileId()); }
    }
    var options = new Options(settings.pricesIncludeTax(), round, discount, serviceCharge, scComps, deliveryAmount, deliveryComps, extras);
    return new Computed(settings, items, BillCalculator.calculate(lines, options), discount, reason, manual, coupon, nc, ncReason, ncLiability, packKind);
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
  private static BigDecimal deliveryTotal(Result r) { return r.lines().stream().filter(l -> "DELIVERY_CHARGE".equals(l.type())).map(BillLine::total).reduce(Money.ZERO, BigDecimal::add); }
  private static BigDecimal packagingTotal(Result r) { return r.lines().stream().filter(l -> "PACKAGING_CHARGE".equals(l.type())).map(BillLine::gross).reduce(Money.ZERO, BigDecimal::add); }
  private static BigDecimal serviceCharge(Result r) { return r.lines().stream().filter(l -> "SERVICE_CHARGE".equals(l.type())).map(BillLine::gross).reduce(Money.ZERO, BigDecimal::add); }

  @Override public BillPreview preview(UUID t, UUID user, UUID orderId, BillIn in) {
    var order = repo.order(t, orderId).orElseThrow(() -> ApiException.notFound("Order"));
    requireBillable(order);
    var c = compute(t, user, order, in, false); var r = c.result();
    return new BillPreview(c.settings().pricesIncludeTax(), m(r.subtotal()), m(r.discountTotal()), m(serviceCharge(r)), m(r.taxTotal()), m(r.totalBeforeRoundOff()), m(r.roundOff()), m(r.grandTotal()),
        r.lines().stream().map(DefaultBillingService::view).toList(), summary(r.lines()),
        c.coupon() == null ? null : c.coupon().code(), c.complimentary(), m(c.ncLiability()));
  }
  private static String m(BigDecimal v) { return Money.round(v).toPlainString(); }
  private static void requireBillable(OrderRow o) {
    if (!"OPEN".equals(o.status()) && !"BILLED".equals(o.status())) throw ApiException.conflict("ORDER_CLOSED", "This order is " + o.status().toLowerCase() + " and cannot be billed");
  }

  @Override @Transactional public BillView generate(UUID t, UUID user, String role, UUID orderId, BillIn in, String token) {
    var order = repo.lockOrder(t, orderId).orElseThrow(() -> ApiException.notFound("Order"));
    requireBillable(order);
    dayClose.requireOrderDayOpen(t, orderId);
    var c = compute(t, user, order, in, true); var r = c.result();
    UUID approver = null;
    if (c.complimentary() && "CASHIER".equals(role)) approver = override.approve(t, user, role, order.outletId(), token);   // a cashier needs a manager's PIN to give a bill away
    if (c.manual() && "CASHIER".equals(role)) {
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
        r.totalBeforeRoundOff(), r.roundOff(), r.grandTotal(), blank(in.customerName()), blank(in.customerPhone()), user, paidNow,
        c.complimentary(), c.ncReason(), c.ncLiability(), c.coupon() == null ? null : c.coupon().couponId(), c.coupon() == null ? null : c.coupon().code(), packagingTotal(r), c.packagingKind(), deliveryTotal(r)));
    for (var l : r.lines()) repo.insertLine(t, billId, l);
    if (c.coupon() != null) coupons.redeem(t, c.coupon(), order.outletId(), billId, order.businessDate());
    OrderStatus.recompute(repo, t, orderId);
    if (paidNow) events.publishEvent(new app.galla.common.BillEvents.BillPaid(t, billId, "BILL_PAID"));   // a free bill is paid the moment it is made
    var number = billNumber("B", fy, seq);
    audit.record(AuditEvent.tenantUser(t, user, "BILL_GENERATED", "bill", billId, Map.of("billNumber", number, "grandTotal", m(r.grandTotal()))));
    if (c.complimentary()) audit.record(AuditEvent.tenantUser(t, user, "NC_BILL_CREATED", "bill", billId,
        Map.of("billNumber", number, "reason", c.ncReason(), "listValue", m(r.subtotal()), "taxLiability", m(c.ncLiability()), "approvedBy", Objects.toString(approver, ""))));
    else if (c.coupon() != null) audit.record(AuditEvent.tenantUser(t, user, "COUPON_REDEEMED", "bill", billId,
        Map.of("code", c.coupon().code(), "amount", m(r.discountTotal()), "billNumber", number)));
    else if (c.discount() != null) audit.record(AuditEvent.tenantUser(t, user, "DISCOUNT_APPLIED", "bill", billId,
        Map.of("type", c.discount().kind().name(), "value", c.discount().value().toPlainString(), "amount", m(r.discountTotal()), "reason", c.discountReason(), "approvedBy", Objects.toString(approver, ""))));
    return repo.bill(t, billId).orElseThrow();
  }
  private static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }

  @Override public List<TipStaffView> tipStaff(UUID t) { return repo.tipStaff(t); }
  @Override public BillView get(UUID t, UUID bill) { return repo.bill(t, bill).orElseThrow(() -> ApiException.notFound("Bill")); }
  @Override public List<BillView> forOrder(UUID t, UUID order) {
    if (repo.order(t, order).isEmpty()) throw ApiException.notFound("Order");
    return repo.billsForOrder(t, order);
  }

  @Override @Transactional public BillView voidBill(UUID t, UUID user, String role, UUID billId, String reason) {
    var bill = repo.lockBill(t, billId).orElseThrow(() -> ApiException.notFound("Bill"));
    if ("VOID".equals(bill.status())) throw ApiException.conflict("BILL_ALREADY_VOID", "This bill is already void");
    if (creditNotes.refundedGrand(t, billId).signum() > 0) throw ApiException.conflict("BILL_HAS_CREDIT_NOTES", "This bill has refunds against it, so it can no longer be voided");
    var paid = repo.paidSoFar(t, billId);
    boolean hadPayments = paid.signum() > 0;   // a free (complimentary or 100% off) bill has no money to give back, so a manager may void it
    if (hadPayments && !"OWNER".equals(role)) throw new ApiException(HttpStatus.FORBIDDEN, "OWNER_ONLY", "Only the owner can void a bill that has payments");
    if (!"OWNER".equals(role) && !"MANAGER".equals(role)) throw new ApiException(HttpStatus.FORBIDDEN, "MANAGER_ONLY", "Only a manager or the owner can void a bill");
    if (hadPayments) repo.refundPayments(t, billId);
    repo.voidBill(t, billId, user, reason.trim());
    events.publishEvent(new app.galla.common.BillEvents.BillVoided(t, billId));
    OrderStatus.recompute(repo, t, bill.orderId());
    audit.record(AuditEvent.tenantUser(t, user, "BILL_VOIDED", "bill", billId, Map.of("billNumber", bill.billNumber(), "reason", reason.trim(), "hadPayments", hadPayments)));
    return repo.bill(t, billId).orElseThrow();
  }
}
