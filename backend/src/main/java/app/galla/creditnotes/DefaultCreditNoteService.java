package app.galla.creditnotes;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.billing.BillNumbers;
import app.galla.common.ApiException;
import app.galla.common.BusinessDate;
import app.galla.common.Money;
import app.galla.creditnotes.CreditNoteDtos.*;
import app.galla.creditnotes.CreditNoteRepository.*;
import app.galla.override.OverrideService;
import app.galla.policy.PolicyService;
import app.galla.reporting.DayCloseGuard;
import app.galla.shifts.ShiftGate;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultCreditNoteService implements CreditNoteService {
  private final CreditNoteRepository repo; private final OverrideService override; private final PolicyService policy; private final DayCloseGuard dayClose;
  private final ShiftGate shifts; private final AuditLog audit; private final Clock clock;
  private final org.springframework.context.ApplicationEventPublisher events;
  DefaultCreditNoteService(CreditNoteRepository repo, OverrideService override, PolicyService policy, DayCloseGuard dayClose, ShiftGate shifts, AuditLog audit, org.springframework.context.ApplicationEventPublisher events, Clock clock) {
    this.repo = repo; this.override = override; this.policy = policy; this.dayClose = dayClose; this.shifts = shifts; this.audit = audit; this.events = events; this.clock = clock;
  }
  private static ApiException unprocessable(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }
  private static String m(BigDecimal v) { return Money.round(v).toPlainString(); }
  private static String q(BigDecimal v) { return v.stripTrailingZeros().toPlainString(); }

  /** What one refunded line takes from the original. */
  record Part(Line line, BigDecimal qty, BigDecimal gross, BigDecimal taxable, BigDecimal tax, List<Comp> comps) {
    BigDecimal total() { return taxable.add(tax); }
  }

  /** Port of tools/reference/credit_note.py refund_line: the last piece takes exactly what is left; a partial piece is pro-rata, never more than what is left. */
  static Part refundLine(Line l, BigDecimal qty) {
    var d = l.done();
    var left = l.qty().subtract(d.qty());
    if (qty.signum() <= 0) throw unprocessable("VALIDATION_FAILED", "Quantity must be more than zero");
    if (qty.compareTo(left) > 0) throw unprocessable("REFUND_EXCEEDS_QUANTITY", "Only " + q(left) + " of " + l.name() + " is left to refund");
    var gLeft = l.gross().subtract(d.gross()); var xLeft = l.taxable().subtract(d.taxable()); var tLeft = l.tax().subtract(d.tax());
    BigDecimal g; BigDecimal x; BigDecimal t;
    if (qty.compareTo(left) == 0) { g = gLeft; x = xLeft; t = tLeft; }
    else {
      var f = qty.divide(l.qty(), 12, RoundingMode.HALF_UP);
      g = Money.round(l.gross().multiply(f)).min(gLeft).max(Money.ZERO);
      x = Money.round(l.taxable().multiply(f)).min(xLeft).max(Money.ZERO);
      t = Money.round(l.tax().multiply(f)).min(tLeft).max(Money.ZERO);
    }
    return new Part(l, qty, g, x, t, splitTax(l, t, qty.compareTo(left) == 0));
  }

  /** Splits the refunded tax across the original components (largest remainder), pushing any overflow to a component that still has room. */
  static List<Comp> splitTax(Line l, BigDecimal tax, boolean last) {
    var cs = l.comps(); int n = cs.size();
    if (n == 0) return List.of();
    var room = new long[n]; var take = new long[n];
    for (int i = 0; i < n; i++) room[i] = Money.toCents(cs.get(i).tax().subtract(l.done().compTax().get(i)));
    if (last) { for (int i = 0; i < n; i++) take[i] = Math.max(0, room[i]); }
    else {
      var w = new long[n]; long sum = 0;
      for (int i = 0; i < n; i++) { w[i] = Math.max(0, Money.toCents(cs.get(i).tax())); sum += w[i]; }
      if (sum == 0) java.util.Arrays.fill(w, 1);
      take = Money.allocate(Money.toCents(tax), w);
      long over = 0;
      for (int i = 0; i < n; i++) if (take[i] > room[i]) { over += take[i] - Math.max(0, room[i]); take[i] = Math.max(0, room[i]); }
      for (int i = 0; i < n && over > 0; i++) { long add = Math.min(over, Math.max(0, room[i]) - take[i]); take[i] += add; over -= add; }
    }
    var out = new ArrayList<Comp>();
    for (int i = 0; i < n; i++) out.add(new Comp(cs.get(i).name(), cs.get(i).rate(), l.taxable(), Money.fromCents(take[i])));
    return out;
  }

  @Override @Transactional
  public CreditNoteView create(UUID t, UUID user, String role, UUID billId, CreditNoteIn in, String token) {
    var bill = repo.lockBill(t, billId).orElseThrow(() -> ApiException.notFound("Bill"));
    if (!"PAID".equals(bill.status())) throw ApiException.conflict("BILL_NOT_PAID", "Only a paid bill can be refunded");
    var reasonCode = in.reasonCode().trim();
    if (!policy.isActiveReason(t, "REFUND", reasonCode)) throw unprocessable("REASON_INVALID", "Pick a reason from the list.");
    if (in.reason().trim().length() < 5) throw unprocessable("VALIDATION_FAILED", "Say why in at least 5 characters");
    var approver = "CASHIER".equals(role) ? override.approve(t, user, role, bill.outletId(), token) : user;

    var now = clock.instant(); var zone = ZoneId.of(bill.timezone());
    var date = BusinessDate.of(now, zone, bill.dayStartHour());
    dayClose.requireOpen(t, bill.outletId(), date);
    var method = in.refundMethod();
    UUID shift = "CASH".equals(method) ? shifts.forPayment(t, bill.outletId(), user).orElse(null) : null;
    if (!"CASH".equals(method) && ("CARD".equals(method) || "UPI".equals(method) || "OTHER".equals(method))
        && (in.refundReference() == null || in.refundReference().isBlank())) throw unprocessable("REFUND_REFERENCE_REQUIRED", "Type the reference of the " + method.toLowerCase() + " refund you made");

    var byId = new HashMap<UUID, Line>();
    for (var l : repo.lines(t, billId)) byId.put(l.id(), l);
    var asked = new HashMap<UUID, BigDecimal>(); var restock = new HashMap<UUID, Boolean>(); var order = new ArrayList<UUID>();
    for (var li : in.lines()) {
      if (!byId.containsKey(li.billLineId())) throw unprocessable("CREDIT_LINE_OTHER_BILL", "That item is not on this bill");
      if (asked.containsKey(li.billLineId())) throw unprocessable("VALIDATION_FAILED", "Each item can appear only once");
      asked.put(li.billLineId(), new BigDecimal(li.quantity())); restock.put(li.billLineId(), Boolean.TRUE.equals(li.restock())); order.add(li.billLineId());
    }
    var parts = new ArrayList<Part>();
    for (var id : order) parts.add(refundLine(byId.get(id), asked.get(id)));
    var tb = parts.stream().map(Part::total).reduce(Money.ZERO, BigDecimal::add);
    var taxable = parts.stream().map(Part::taxable).reduce(Money.ZERO, BigDecimal::add);
    var tax = parts.stream().map(Part::tax).reduce(Money.ZERO, BigDecimal::add);

    var refundedBefore = repo.refundedBeforeRound(t, billId); var refundedGrand = repo.refundedGrand(t, billId);
    BigDecimal gt;
    if (refundedBefore.add(tb).compareTo(bill.totalBeforeRoundOff()) == 0) gt = bill.grandTotal().subtract(refundedGrand);   // the last piece: the customer gets back exactly what they paid
    else gt = "NONE".equals(bill.roundOffMode()) ? tb : tb.setScale(0, RoundingMode.FLOOR).setScale(2);
    if (gt.signum() <= 0) throw unprocessable("REFUND_TOO_SMALL", "That refund comes to less than one rupee after rounding");
    if (refundedGrand.add(gt).compareTo(bill.grandTotal()) > 0) throw unprocessable("REFUND_EXCEEDS_BILL_TOTAL", "The refunds would be more than the bill total");
    var roundOff = Money.round(gt.subtract(tb));

    var fy = BillNumbers.fiscalYear(date, bill.fiscalYearStartMonth());
    var seq = repo.nextSeq(bill.outletId(), fy);
    var number = BillNumbers.billNumber("CN", fy, seq);
    UUID noteId;
    try {
      noteId = repo.insertNote(t, new NewNote(bill.outletId(), billId, fy, seq, number, date, reasonCode, in.reason().trim(), method,
          in.refundReference() == null || in.refundReference().isBlank() ? null : in.refundReference().trim(), shift, taxable, tax, tb, roundOff, gt, approver, user));
      for (var p : parts) repo.insertLine(t, noteId, new NewLine(p.line().id(), p.qty(), p.gross(), p.gross().subtract(p.taxable()).max(Money.ZERO), p.taxable(), p.tax(), p.total(), restock.get(p.line().id()), p.comps()));
    } catch (DataIntegrityViolationException e) { throw map(e); }
    boolean complete = refundedGrand.add(gt).compareTo(bill.grandTotal()) == 0;
    if (complete) repo.releaseCoupon(t, billId);
    events.publishEvent(new app.galla.common.BillEvents.CreditNoteIssued(t, billId, noteId));
    audit.record(AuditEvent.tenantUser(t, user, "CREDIT_NOTE_CREATED", "credit_note", noteId, Map.of("number", number, "billNumber", bill.billNumber(), "grandTotal", m(gt), "method", method, "reasonCode", reasonCode, "approvedBy", approver.toString(), "complete", complete)));
    return repo.get(t, noteId).orElseThrow();
  }

  private static ApiException map(DataIntegrityViolationException e) {
    var msg = String.valueOf(e.getMostSpecificCause().getMessage());
    for (var c : List.of("REFUND_EXCEEDS_QUANTITY", "REFUND_EXCEEDS_AMOUNT", "REFUND_EXCEEDS_TAXABLE", "REFUND_EXCEEDS_TAX", "REFUND_EXCEEDS_GROSS", "REFUND_EXCEEDS_BILL_TOTAL", "CREDIT_LINE_OTHER_BILL"))
      if (msg.contains(c)) return unprocessable(c, "That refund is more than what was sold. Reload and try again.");
    if (msg.contains("CREDIT_NOTE_NEEDS_PAID_BILL")) return ApiException.conflict("BILL_NOT_PAID", "Only a paid bill can be refunded");
    throw e;
  }

  @Override public Refundable refundable(UUID t, UUID billId) {
    var bill = repo.bill(t, billId).orElseThrow(() -> ApiException.notFound("Bill"));
    var refunded = repo.refundedGrand(t, billId);
    var lines = repo.lines(t, billId).stream().map(l -> new RefundableLine(l.id(), l.lineNo(), l.type(), l.name(), q(l.qty()), q(l.done().qty()), q(l.qty().subtract(l.done().qty())), m(l.unitPrice()), m(l.total()), m(l.done().total()))).toList();
    return new Refundable(billId, bill.billNumber(), bill.status(), m(bill.grandTotal()), m(refunded), m(bill.grandTotal().subtract(refunded)), repo.paidMethods(t, billId), lines);
  }
  @Override public List<CreditNoteView> forBill(UUID t, UUID billId) { repo.bill(t, billId).orElseThrow(() -> ApiException.notFound("Bill")); return repo.forBill(t, billId); }
  @Override public CreditNoteView get(UUID t, UUID id) { return repo.get(t, id).orElseThrow(() -> ApiException.notFound("Credit note")); }
}
