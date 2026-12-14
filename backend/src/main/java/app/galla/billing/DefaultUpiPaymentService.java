package app.galla.billing;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.billing.BillingDtos.*;
import app.galla.common.ApiException;
import app.galla.common.Money;
import app.galla.subscription.UpiLink;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultUpiPaymentService implements UpiPaymentService {
  /** How long a QR can be confirmed. After this the payment turns EXPIRED and a new QR is needed. */
  static final Duration QR_VALID_FOR = Duration.ofMinutes(10);
  private final BillingRepository repo; private final AuditLog audit; private final Clock clock; private final app.galla.shifts.ShiftGate shifts;
  private final org.springframework.context.ApplicationEventPublisher events;
  DefaultUpiPaymentService(BillingRepository repo, AuditLog audit, org.springframework.context.ApplicationEventPublisher events, Clock clock, app.galla.shifts.ShiftGate shifts) { this.repo = repo; this.audit = audit; this.events = events; this.clock = clock; this.shifts = shifts; }

  @Override @Transactional public UpiQr createQr(UUID t, UUID user, UUID billId, UUID accountId, String tipAmount, UUID tipStaff) {
    var bill = repo.lockBill(t, billId).orElseThrow(() -> ApiException.notFound("Bill"));
    if ("VOID".equals(bill.status())) throw ApiException.conflict("BILL_VOID", "A void bill cannot take payments");
    if ("PAID".equals(bill.status())) throw ApiException.conflict("BILL_ALREADY_PAID", "This bill is already fully paid");
    var shift = shifts.forPayment(t, bill.outletId(), user).orElse(null);   // 409 SHIFT_REQUIRED comes before any setup problem: it is the cashier's to fix
    var account = repo.usableAccount(t, bill.outletId(), accountId).orElseThrow(() -> new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "NO_PAYMENT_ACCOUNT",
        accountId == null ? "No UPI account is set up. Ask the owner to add a UPI ID in Settings." : "That UPI account is not available. Choose another one."));
    var tip = Tips.check(repo, t, bill.outletId(), tipAmount, tipStaff);
    var remaining = Money.round(bill.grandTotal().subtract(repo.paidSoFar(t, billId)));
    if (remaining.signum() <= 0) throw ApiException.conflict("BILL_ALREADY_PAID", "This bill is already fully paid");
    repo.failPending(t, billId);                                       // a new QR replaces the old one: only one live QR per bill
    var expires = clock.instant().plus(QR_VALID_FOR);
    var link = UpiLink.build(account.vpa(), account.payeeName() == null || account.payeeName().isBlank() ? account.label() : account.payeeName(), remaining.add(tip.amount()), bill.billNumber());   // the guest pays bill + tip in one scan
    var id = repo.insertPendingUpi(t, bill.outletId(), billId, remaining, link, expires, account.id(), user, shift, tip.amount(), tip.staff());
    audit.record(AuditEvent.tenantUser(t, user, "UPI_QR_CREATED", "bill", billId, Map.of("billNumber", bill.billNumber(), "amount", remaining.toPlainString(), "paymentId", id.toString(), "account", account.label(), "tip", tip.amount().toPlainString())));
    return new UpiQr(id, link, remaining.toPlainString(), expires, "MANUAL", account.label(), account.payeeName(), account.vpa(), tip.amount().toPlainString(), remaining.add(tip.amount()).toPlainString());
  }

  /** Locks the bill first (the same order every payment path uses), then re-reads the payment, so two cashiers cannot both apply it. */
  private BillingRepository.PendingPayment lockedPending(UUID t, UUID paymentId, boolean forConfirm) {
    var first = repo.payment(t, paymentId).filter(p -> "UPI".equals(p.method())).orElseThrow(() -> ApiException.notFound("Payment"));
    repo.lockBill(t, first.billId());
    var p = repo.payment(t, paymentId).orElseThrow(() -> ApiException.notFound("Payment"));
    if (!"PENDING".equals(p.status())) throw ApiException.conflict("PAYMENT_NOT_PENDING", "This payment is " + p.status().toLowerCase() + " and can no longer be " + (forConfirm ? "confirmed" : "cancelled"));
    return p;
  }

  /** An ApiException must not roll back: finding the QR expired has to stay saved as EXPIRED. Every other refusal happens before anything is written. */
  @Override @Transactional(noRollbackFor = ApiException.class) public BillView confirm(UUID t, UUID user, UUID paymentId, String reference) {
    var p = lockedPending(t, paymentId, true);
    var bill = repo.lockBill(t, p.billId()).orElseThrow(() -> ApiException.notFound("Bill"));
    if ("VOID".equals(bill.status())) throw ApiException.conflict("BILL_VOID", "This bill was cancelled");
    if (p.expiresAt() != null && !clock.instant().isBefore(p.expiresAt())) {
      repo.setPaymentStatus(t, paymentId, "EXPIRED");
      throw ApiException.conflict("PAYMENT_EXPIRED", "This QR has expired. Create a new QR for the balance.");
    }
    var paid = repo.paidSoFar(t, bill.id());
    var remaining = bill.grandTotal().subtract(paid);
    if (p.amount().compareTo(remaining) > 0) throw ApiException.conflict("AMOUNT_EXCEEDS_REMAINING", "The bill was part-paid meanwhile, so this QR is for more than the " + Money.round(remaining).toPlainString() + " still due. Cancel it and create a new QR.");
    repo.confirmUpi(t, paymentId, user, reference == null || reference.isBlank() ? null : reference.trim());
    var total = paid.add(p.amount());
    if (total.compareTo(bill.grandTotal()) == 0) { repo.markPaid(t, bill.id(), total); OrderStatus.recompute(repo, t, bill.orderId()); events.publishEvent(new app.galla.common.BillEvents.BillPaid(t, bill.id(), "BILL_PAID")); }
    else repo.setAmountPaid(t, bill.id(), total);
    audit.record(AuditEvent.tenantUser(t, user, "PAYMENT_RECORDED", "bill", bill.id(), Map.of("billNumber", bill.billNumber(), "method", "UPI", "amount", p.amount().toPlainString(), "paymentId", paymentId.toString(), "confirmedBy", user.toString())));
    return repo.bill(t, bill.id()).orElseThrow();
  }

  @Override @Transactional public BillView cancel(UUID t, UUID user, UUID paymentId) {
    var p = lockedPending(t, paymentId, false);
    repo.setPaymentStatus(t, paymentId, "FAILED");
    audit.record(AuditEvent.tenantUser(t, user, "UPI_QR_CANCELLED", "bill", p.billId(), Map.of("paymentId", paymentId.toString())));
    return repo.bill(t, p.billId()).orElseThrow();
  }
}
