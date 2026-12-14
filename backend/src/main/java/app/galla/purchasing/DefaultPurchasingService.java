package app.galla.purchasing;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.common.BusinessDate;
import app.galla.inventory.InventoryRepository;
import app.galla.inventory.InventoryRepository.Level;
import app.galla.inventory.InventoryRepository.Movement;
import app.galla.purchasing.PurchasingDtos.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultPurchasingService implements PurchasingService {
  private static final Set<String> METHODS = Set.of("CASH", "UPI", "BANK_TRANSFER", "CHEQUE", "CARD", "OTHER");
  private static final BigDecimal HUNDRED = BigDecimal.valueOf(100), ALERT = BigDecimal.TEN;
  private final PurchasingRepository repo; private final InventoryRepository inv; private final AuditLog audit; private final Clock clock;
  DefaultPurchasingService(PurchasingRepository repo, InventoryRepository inv, AuditLog audit, Clock clock) { this.repo = repo; this.inv = inv; this.audit = audit; this.clock = clock; }

  private static ApiException bad(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }
  private void outlet(UUID t, UUID o) { if (!inv.outletExists(t, o)) throw ApiException.notFound("Outlet"); }
  private void vendor(UUID t, UUID v) { if (!inv.vendorExists(t, v)) throw ApiException.notFound("Vendor"); }
  private static BigDecimal r2(BigDecimal v) { return v.setScale(2, RoundingMode.HALF_UP); }

  /** What an outflow is valued at; the database trigger checks the same rule. */
  private static String basis(Level lv) { return lv.onHand().signum() > 0 && lv.avgCostKnown() ? "AVERAGE" : lv.lastPurchaseCost() != null ? "LAST_PURCHASE" : "UNKNOWN"; }
  private static BigDecimal unitCost(Level lv) { return switch (basis(lv)) { case "AVERAGE" -> lv.avgCost(); case "LAST_PURCHASE" -> lv.lastPurchaseCost(); default -> BigDecimal.ZERO; }; }

  private record Priced(BuyLineIn in, InventoryRepository.Item item, BigDecimal amount) {}
  private List<Priced> priced(UUID t, List<BuyLineIn> lines) {
    var seen = new HashSet<UUID>(); var out = new ArrayList<Priced>();
    for (var l : lines) {
      if (!seen.add(l.stockItemId())) throw bad("DUPLICATE_ITEM", "Each item can appear once. Add the quantities together.");
      var it = inv.item(t, l.stockItemId()).orElseThrow(() -> ApiException.notFound("Stock item"));
      if (!it.trackStock() || !it.active()) throw bad("ITEM_NOT_TRACKED", it.name() + " is not tracked or is switched off.");
      out.add(new Priced(l, it, r2(l.quantity().multiply(l.unitPrice()))));
    }
    return out;
  }

  // ------------------------------------------------------------------ purchase orders
  @Override @Transactional public PoView createPo(UUID t, UUID user, PoIn in) {
    outlet(t, in.outletId()); vendor(t, in.vendorId());
    var lines = priced(t, in.lines()); var id = UUID.randomUUID();
    repo.insertPo(id, t, in.outletId(), in.vendorId(), inv.nextNumber(in.outletId(), "PO"), in.expectedDate(), blank(in.notes()), total(lines), user);
    lines.forEach(l -> repo.insertPoLine(id, l.item().id(), l.in().quantity(), l.in().unitPrice()));
    audit.record(AuditEvent.tenantUser(t, user, "PO_CREATED", "purchase_order", id, Map.of("lines", lines.size())));
    return po(t, id);
  }
  private static BigDecimal total(List<Priced> l) { return l.stream().map(Priced::amount).reduce(BigDecimal.ZERO, BigDecimal::add); }
  private static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }

  @Override @Transactional public PoView updatePo(UUID t, UUID user, UUID id, PoIn in) {
    var p = repo.po(t, id, true).orElseThrow(() -> ApiException.notFound("Purchase order"));
    if (!"DRAFT".equals(p.status())) throw ApiException.conflict("PO_NOT_DRAFT", "Only a draft order can be changed.");
    vendor(t, in.vendorId());
    var lines = priced(t, in.lines());
    repo.updatePoHeader(id, in.vendorId(), in.expectedDate(), blank(in.notes()), total(lines));
    repo.deletePoLines(id); lines.forEach(l -> repo.insertPoLine(id, l.item().id(), l.in().quantity(), l.in().unitPrice()));
    audit.record(AuditEvent.tenantUser(t, user, "PO_UPDATED", "purchase_order", id, Map.of("lines", lines.size())));
    return po(t, id);
  }
  @Override public PoView po(UUID t, UUID id) { return repo.po(t, id, false).orElseThrow(() -> ApiException.notFound("Purchase order")); }
  @Override public List<PoSummary> pos(UUID t, UUID o, String status) { outlet(t, o); return repo.pos(t, o, blank(status), 200); }

  @Override @Transactional public PoView sendPo(UUID t, UUID user, UUID id) {
    var p = repo.po(t, id, true).orElseThrow(() -> ApiException.notFound("Purchase order"));
    if (!"DRAFT".equals(p.status())) throw ApiException.conflict("PO_NOT_DRAFT", "This order was already sent.");
    repo.setPoStatus(id, "SENT", true, null);
    audit.record(AuditEvent.tenantUser(t, user, "PO_SENT", "purchase_order", id, Map.of("number", p.number())));
    return po(t, id);
  }
  @Override @Transactional public PoView cancelPo(UUID t, UUID user, UUID id, String reason) {
    var p = repo.po(t, id, true).orElseThrow(() -> ApiException.notFound("Purchase order"));
    if (!Set.of("DRAFT", "SENT", "PARTIALLY_RECEIVED").contains(p.status())) throw ApiException.conflict("PO_CLOSED", "This order is already " + p.status().toLowerCase().replace('_', ' ') + ".");
    repo.setPoStatus(id, "CANCELLED", false, reason.trim());
    audit.record(AuditEvent.tenantUser(t, user, "PO_CANCELLED", "purchase_order", id, Map.of("reason", reason.trim())));
    return po(t, id);
  }

  // ------------------------------------------------------------------ goods receipts
  private record Totals(BigDecimal sub, BigDecimal tax, BigDecimal other, BigDecimal round, BigDecimal total) {}
  private Totals totals(GrnIn in, List<Priced> lines) {
    var sub = total(lines); var tax = nz(in.taxTotal()); var other = nz(in.otherCharges()); var rnd = nz(in.roundOff());
    var tot = sub.add(tax).add(other).add(rnd);
    if (tot.signum() < 0) throw bad("TOTAL_NEGATIVE", "The round-off makes the total negative.");
    return new Totals(sub, tax, other, rnd, tot);
  }
  private static BigDecimal nz(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }

  private void checkGrnInput(UUID t, GrnIn in, UUID except, List<Priced> lines) {
    outlet(t, in.outletId()); vendor(t, in.vendorId());
    if (in.poId() != null) {
      var p = repo.po(t, in.poId(), false).orElseThrow(() -> ApiException.notFound("Purchase order"));
      if (!p.outletId().equals(in.outletId()) || !p.vendorId().equals(in.vendorId())) throw bad("PO_MISMATCH", "That order belongs to another vendor or outlet.");
      if (!Set.of("SENT", "PARTIALLY_RECEIVED").contains(p.status())) throw ApiException.conflict("PO_NOT_OPEN", "Goods can only be received against an order that was sent and is still open.");
      var ok = new HashMap<UUID, UUID>(); p.lines().forEach(l -> ok.put(l.id(), l.stockItemId()));
      for (var l : lines) if (l.in().poLineId() != null && !l.item().id().equals(ok.get(l.in().poLineId()))) throw bad("PO_LINE_MISMATCH", "A line does not match the purchase order.");
    }
    if (blank(in.invoiceNumber()) != null && repo.invoiceTaken(t, in.vendorId(), in.invoiceNumber(), except)) throw ApiException.conflict("DUPLICATE_VENDOR_INVOICE", "This vendor invoice number was already entered.");
  }
  private void writeGrnLines(UUID id, List<Priced> lines) {
    for (var l : lines) {
      var ptb = l.item().purchaseToBase();
      repo.insertGrnLine(id, l.in().poLineId(), l.item().id(), l.in().quantity(), l.item().purchaseUnit(), ptb, l.in().quantity().multiply(ptb).setScale(4, RoundingMode.HALF_UP), l.in().unitPrice(), l.in().unitPrice().divide(ptb, 6, RoundingMode.HALF_UP), l.amount());
    }
  }

  @Override @Transactional public GrnView createGrn(UUID t, UUID user, GrnIn in) {
    var lines = priced(t, in.lines()); checkGrnInput(t, in, null, lines);
    var tt = totals(in, lines); var id = UUID.randomUUID();
    try {
      repo.insertGrn(id, t, in.outletId(), in.vendorId(), in.poId(), inv.nextNumber(in.outletId(), "GRN"), blank(in.invoiceNumber()), in.invoiceDate(), in.dueDate(), tt.sub(), tt.tax(), tt.other(), tt.round(), tt.total(), blank(in.notes()), user);
      writeGrnLines(id, lines);
    } catch (DataIntegrityViolationException e) { throw mapDuplicate(e); }
    audit.record(AuditEvent.tenantUser(t, user, "GRN_CREATED", "goods_receipt", id, Map.of("lines", lines.size())));
    return grn(t, id);
  }
  private static RuntimeException mapDuplicate(DataIntegrityViolationException e) {
    return String.valueOf(e.getMostSpecificCause().getMessage()).contains("ux_grn_vendor_invoice") ? ApiException.conflict("DUPLICATE_VENDOR_INVOICE", "This vendor invoice number was already entered.") : e;
  }
  @Override @Transactional public GrnView updateGrn(UUID t, UUID user, UUID id, GrnIn in) {
    var g = repo.grn(t, id, true).orElseThrow(() -> ApiException.notFound("Goods receipt"));
    if (!"DRAFT".equals(g.status())) throw ApiException.conflict("GRN_NOT_DRAFT", "Only a draft receipt can be changed.");
    if (!g.outletId().equals(in.outletId())) throw bad("OUTLET_CHANGE", "A receipt cannot move to another outlet.");
    var lines = priced(t, in.lines()); checkGrnInput(t, in, id, lines);
    var tt = totals(in, lines);
    try {
      repo.updateGrnHeader(id, in.vendorId(), in.poId(), blank(in.invoiceNumber()), in.invoiceDate(), in.dueDate(), tt.sub(), tt.tax(), tt.other(), tt.round(), tt.total(), blank(in.notes()));
      repo.deleteGrnLines(id); writeGrnLines(id, lines);
    } catch (DataIntegrityViolationException e) { throw mapDuplicate(e); }
    return grn(t, id);
  }
  @Override @Transactional public void deleteGrn(UUID t, UUID user, UUID id) {
    var g = repo.grn(t, id, true).orElseThrow(() -> ApiException.notFound("Goods receipt"));
    if (!"DRAFT".equals(g.status())) throw ApiException.conflict("GRN_NOT_DRAFT", "Only a draft receipt can be deleted.");
    repo.deleteGrnLines(id); repo.deleteGrn(id);
    audit.record(AuditEvent.tenantUser(t, user, "GRN_DELETED", "goods_receipt", id, Map.of("number", g.number())));
  }
  @Override public GrnView grn(UUID t, UUID id) { return repo.grn(t, id, false).orElseThrow(() -> ApiException.notFound("Goods receipt")); }
  @Override public List<GrnSummary> grns(UUID t, UUID o, String status) { outlet(t, o); return repo.grns(t, o, blank(status), 200); }

  private void move(UUID t, UUID user, UUID outlet, UUID item, String kind, BigDecimal qty, BigDecimal cost, String basis, UUID grn, String dedupe, String note) {
    var clk = inv.clock(t, outlet); var now = clock.instant();
    inv.insertMovement(new Movement(UUID.randomUUID(), t, outlet, item, kind, qty, cost, basis, now, BusinessDate.of(now, clk.timezone(), clk.dayStartHour()), user, null, note, "GRN", grn, dedupe));
  }

  @Override @Transactional public GrnView postGrn(UUID t, UUID user, UUID id) {
    var g = repo.grn(t, id, true).orElseThrow(() -> ApiException.notFound("Goods receipt"));
    if (!"DRAFT".equals(g.status())) throw ApiException.conflict("GRN_NOT_DRAFT", "This receipt was already posted or voided.");
    if (g.invoiceNumber() == null || g.invoiceNumber().isBlank() || g.invoiceDate() == null) throw bad("INVOICE_REQUIRED", "Enter the vendor's invoice number and date before posting.");
    if (g.lines().isEmpty()) throw bad("NO_LINES", "Add at least one item.");
    if (repo.invoiceTaken(t, g.vendorId(), g.invoiceNumber(), id)) throw ApiException.conflict("DUPLICATE_VENDOR_INVOICE", "This vendor invoice number was already entered.");
    var now = clock.instant();
    try {
      for (var l : g.lines().stream().sorted(Comparator.comparing(GrnLineView::stockItemId)).toList()) {
        var lv = inv.lockLevel(t, g.outletId(), l.stockItemId());
        if (lv.lastPurchaseCost() != null && lv.lastPurchaseCost().signum() > 0) {
          var pct = l.unitCostBase().subtract(lv.lastPurchaseCost()).multiply(HUNDRED).divide(lv.lastPurchaseCost(), 2, RoundingMode.HALF_UP);
          repo.setLinePrice(l.id(), pct, pct.abs().compareTo(ALERT) >= 0);
        }
        move(t, user, g.outletId(), l.stockItemId(), "PURCHASE", l.quantityBase(), l.unitCostBase(), "ACTUAL", id, "GRN:" + id + ":" + l.stockItemId(), null);
      }
    } catch (DataIntegrityViolationException e) { throw mapStock(e); }
    repo.markPosted(id, user, now);
    if (g.poId() != null) { for (var l : g.lines()) { var pl = poLineOf(t, g, l); if (pl != null) repo.addReceived(pl, l.quantity()); } refreshPo(t, g.poId()); }
    audit.record(AuditEvent.tenantUser(t, user, "GRN_POSTED", "goods_receipt", id, Map.of("number", g.number(), "total", g.total().toPlainString())));
    return grn(t, id);
  }
  /** The purchase-order line a receipt line was entered against (matched by item, since one line per item). */
  private UUID poLineOf(UUID t, GrnView g, GrnLineView l) {
    return repo.po(t, g.poId(), false).flatMap(p -> p.lines().stream().filter(x -> x.stockItemId().equals(l.stockItemId())).findFirst()).map(PoLineView::id).orElse(null);
  }
  private void refreshPo(UUID t, UUID poId) {
    var p = repo.po(t, poId, true).orElse(null);
    if (p == null || "CANCELLED".equals(p.status())) return;
    boolean all = p.lines().stream().allMatch(x -> x.receivedQty().compareTo(x.orderedQty()) >= 0);
    boolean none = p.lines().stream().allMatch(x -> x.receivedQty().signum() == 0);
    repo.setPoStatus(poId, all ? "RECEIVED" : none ? "SENT" : "PARTIALLY_RECEIVED", false, null);
  }
  private static RuntimeException mapStock(DataIntegrityViolationException e) {
    var m = String.valueOf(e.getMostSpecificCause().getMessage());
    if (m.contains("NEGATIVE_STOCK_BLOCKED")) return ApiException.conflict("NEGATIVE_STOCK_BLOCKED", "There is not enough stock, and this outlet does not allow stock to go below zero.");
    if (m.contains("COST_BASIS_MISMATCH")) return ApiException.conflict("STOCK_CHANGED", "Stock changed while you were saving. Please try again.");
    return e;
  }

  @Override @Transactional public GrnView voidGrn(UUID t, UUID user, UUID id, String reason) {
    var g = repo.grn(t, id, true).orElseThrow(() -> ApiException.notFound("Goods receipt"));
    if (!"POSTED".equals(g.status())) throw ApiException.conflict("GRN_NOT_POSTED", "Only a posted receipt can be voided.");
    if (repo.hasPayments(id)) throw ApiException.conflict("GRN_HAS_PAYMENTS", "This invoice has payments recorded. Void those payments first.");
    try {
      for (var l : g.lines().stream().sorted(Comparator.comparing(GrnLineView::stockItemId)).toList()) {
        var lv = inv.lockLevel(t, g.outletId(), l.stockItemId());
        if (lv.onHand().compareTo(l.quantityBase()) < 0 && !allowNegative(t, g.outletId())) throw ApiException.conflict("GRN_VOID_STOCK_USED", "Some of this stock has already been used, so the receipt cannot be voided.");
        move(t, user, g.outletId(), l.stockItemId(), "VENDOR_RETURN", l.quantityBase().negate(), unitCost(lv), basis(lv), id, "GRNVOID:" + id + ":" + l.stockItemId(), "Receipt " + g.number() + " voided");
      }
    } catch (DataIntegrityViolationException e) {
      var x = mapStock(e);
      if (x instanceof ApiException a && "NEGATIVE_STOCK_BLOCKED".equals(a.code())) throw ApiException.conflict("GRN_VOID_STOCK_USED", "Some of this stock has already been used, so the receipt cannot be voided.");
      throw x;
    }
    repo.markVoid(id, reason.trim());
    if (g.poId() != null) { for (var l : g.lines()) { var pl = poLineOf(t, g, l); if (pl != null) repo.addReceived(pl, l.quantity().negate()); } refreshPo(t, g.poId()); }
    audit.record(AuditEvent.tenantUser(t, user, "GRN_VOIDED", "goods_receipt", id, Map.of("number", g.number(), "reason", reason.trim())));
    return grn(t, id);
  }

  private boolean allowNegative(UUID t, UUID outlet) { return "ALLOW".equals(inv.settings(t, outlet).negativeStockPolicy()); }

  // ------------------------------------------------------------------ vendor payments
  private LocalDate today(UUID t, UUID outlet) {
    var clk = inv.clock(t, outlet); return BusinessDate.of(clock.instant(), clk.timezone(), clk.dayStartHour());
  }
  @Override @Transactional public PaymentView pay(UUID t, UUID user, PaymentIn in) {
    vendor(t, in.vendorId());
    if (!METHODS.contains(in.method())) throw bad("BAD_METHOD", "Choose cash, UPI, bank transfer, cheque, card or other.");
    if (in.outletId() != null) outlet(t, in.outletId());
    if (in.paidOn() == null && in.outletId() == null) throw bad("PAID_ON_REQUIRED", "Enter the date of the payment.");
    var allocs = in.allocations() == null ? List.<AllocationIn>of() : in.allocations();
    var sum = allocs.stream().map(AllocationIn::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    if (sum.compareTo(in.amount()) > 0) throw bad("ALLOCATION_EXCEEDS_PAYMENT", "The amounts set against invoices add up to more than the payment.");
    if (allocs.stream().map(AllocationIn::grnId).distinct().count() != allocs.size()) throw bad("DUPLICATE_INVOICE", "An invoice appears twice.");
    for (var a : allocs) {
      var g = repo.grn(t, a.grnId(), true).orElseThrow(() -> ApiException.notFound("Invoice"));
      if (!"POSTED".equals(g.status()) || !g.vendorId().equals(in.vendorId())) throw bad("ALLOCATION_INVALID", "Invoice " + g.number() + " cannot be paid from this payment.");
      if (a.amount().compareTo(g.total().subtract(g.paid())) > 0) throw ApiException.conflict("ALLOCATION_EXCEEDS_INVOICE", "Invoice " + g.number() + " has only " + g.total().subtract(g.paid()).toPlainString() + " left to pay.");
    }
    var id = UUID.randomUUID();
    repo.insertPayment(id, t, in.vendorId(), in.outletId(), in.paidOn() != null ? in.paidOn() : today(t, in.outletId()), in.amount(), in.method(), blank(in.reference()), user);
    allocs.forEach(a -> repo.insertAllocation(id, a.grnId(), a.amount()));
    audit.record(AuditEvent.tenantUser(t, user, "VENDOR_PAYMENT", "vendor_payment", id, Map.of("amount", in.amount().toPlainString(), "method", in.method())));
    return repo.payment(t, id).orElseThrow();
  }
  @Override @Transactional public PaymentView voidPayment(UUID t, UUID user, UUID id) {
    var p = repo.payment(t, id).orElseThrow(() -> ApiException.notFound("Payment"));
    if (p.voidedAt() != null) throw ApiException.conflict("PAYMENT_VOIDED", "This payment was already voided.");
    repo.voidPayment(id, clock.instant());
    audit.record(AuditEvent.tenantUser(t, user, "VENDOR_PAYMENT_VOIDED", "vendor_payment", id, Map.of("amount", p.amount().toPlainString())));
    return repo.payment(t, id).orElseThrow();
  }
  @Override public List<PaymentView> payments(UUID t, UUID v) { if (v != null) vendor(t, v); return repo.payments(t, v, 200); }

  @Override public Payables payables(UUID t, UUID outlet, UUID vendor) {
    outlet(t, outlet); if (vendor != null) vendor(t, vendor);
    var asOf = today(t, outlet);
    var rows = repo.openInvoices(t, vendor, null, asOf); var credits = repo.credits(t, vendor);
    var by = new LinkedHashMap<UUID, List<PayableRow>>();
    rows.forEach(r -> by.computeIfAbsent(r.vendorId(), k -> new ArrayList<>()).add(r));
    credits.keySet().forEach(k -> by.computeIfAbsent(k, x -> new ArrayList<>()));
    var out = new ArrayList<VendorDue>(); var total = BigDecimal.ZERO;
    for (var e : by.entrySet()) {
      var list = e.getValue(); BigDecimal inv = BigDecimal.ZERO, paid = BigDecimal.ZERO, c0 = BigDecimal.ZERO, c1 = BigDecimal.ZERO, c2 = BigDecimal.ZERO, c3 = BigDecimal.ZERO;
      for (var r : list) {
        inv = inv.add(r.total()); paid = paid.add(r.paid());
        if (r.daysOverdue() == 0) c0 = c0.add(r.balance()); else if (r.daysOverdue() <= 30) c1 = c1.add(r.balance()); else if (r.daysOverdue() <= 60) c2 = c2.add(r.balance()); else c3 = c3.add(r.balance());
      }
      var cr = credits.getOrDefault(e.getKey(), BigDecimal.ZERO); var bal = inv.subtract(paid).subtract(cr);
      var name = list.isEmpty() ? vendorName(t, e.getKey()) : list.get(0).vendorName();
      out.add(new VendorDue(e.getKey(), name, inv, paid, cr, bal, c0, c1, c2, c3)); total = total.add(bal);
    }
    out.sort(Comparator.comparing(VendorDue::balance).reversed());
    return new Payables(asOf, total, out, rows);
  }
  private String vendorName(UUID t, UUID id) { return inv.vendors(t).stream().filter(v -> v.id().equals(id)).map(v -> v.name()).findFirst().orElse("Vendor"); }

  // ------------------------------------------------------------------ returns
  @Override @Transactional public ReturnView returnToVendor(UUID t, UUID user, ReturnIn in) {
    outlet(t, in.outletId()); vendor(t, in.vendorId());
    if (in.grnId() != null) {
      var g = repo.grn(t, in.grnId(), false).orElseThrow(() -> ApiException.notFound("Goods receipt"));
      if (!"POSTED".equals(g.status()) || !g.vendorId().equals(in.vendorId()) || !g.outletId().equals(in.outletId())) throw bad("GRN_MISMATCH", "That receipt is not a posted receipt from this vendor at this outlet.");
    }
    var seen = new HashSet<UUID>(); var id = UUID.randomUUID(); var credit = BigDecimal.ZERO; var rows = new ArrayList<Object[]>();
    var number = inv.nextNumber(in.outletId(), "RET");
    try {
      for (var l : in.lines().stream().sorted(Comparator.comparing(ReturnLineIn::stockItemId)).toList()) {
        if (!seen.add(l.stockItemId())) throw bad("DUPLICATE_ITEM", "Each item can appear once.");
        var it = inv.item(t, l.stockItemId()).orElseThrow(() -> ApiException.notFound("Stock item"));
        if (!it.trackStock()) throw bad("ITEM_NOT_TRACKED", it.name() + " is not tracked.");
        var qb = l.quantity().multiply(it.purchaseToBase()).setScale(4, RoundingMode.HALF_UP);
        var lv = inv.lockLevel(t, in.outletId(), it.id()); var cost = unitCost(lv);
        if (lv.onHand().compareTo(qb) < 0 && !allowNegative(t, in.outletId())) throw ApiException.conflict("NEGATIVE_STOCK_BLOCKED", "There is not enough of " + it.name() + " in stock to return that much.");
        credit = credit.add(r2(qb.multiply(cost))); rows.add(new Object[] {it.id(), qb, cost, basis(lv)});
      }
      var clk = inv.clock(t, in.outletId()); var now = clock.instant(); var date = BusinessDate.of(now, clk.timezone(), clk.dayStartHour());
      repo.insertReturn(id, t, in.outletId(), in.vendorId(), in.grnId(), number, in.reason().trim(), credit, user, now);
      for (var r : rows) {
        repo.insertReturnLine(id, (UUID) r[0], (BigDecimal) r[1]);
        inv.insertMovement(new Movement(UUID.randomUUID(), t, in.outletId(), (UUID) r[0], "VENDOR_RETURN", ((BigDecimal) r[1]).negate(), (BigDecimal) r[2], (String) r[3], now, date, user, null, in.reason().trim(), "PURCHASE_RETURN", id, "RET:" + id + ":" + r[0]));
      }
    } catch (DataIntegrityViolationException e) { throw mapStock(e); }
    audit.record(AuditEvent.tenantUser(t, user, "PURCHASE_RETURN", "purchase_return", id, Map.of("credit", credit.toPlainString())));
    return repo.returns(t, in.outletId(), 1).get(0);
  }
  @Override public List<ReturnView> returns(UUID t, UUID o) { outlet(t, o); return repo.returns(t, o, 100); }
}
