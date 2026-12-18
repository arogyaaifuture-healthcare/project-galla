package app.galla.billing;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.billing.BillingDtos.*;
import app.galla.billing.BillingRepository.NewPayment;
import app.galla.common.ApiException;
import app.galla.common.Money;
import app.galla.shifts.ShiftGate;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Plan 5.9: one transaction with a row lock on the bill, so two cashiers paying at once can never overpay it. */
@Service
class DefaultPaymentService implements PaymentService {
  private final BillingRepository repo; private final AuditLog audit; private final ShiftGate shifts;
  private final org.springframework.context.ApplicationEventPublisher events; private final app.galla.common.CustomerAccounts accounts;
  DefaultPaymentService(BillingRepository repo, AuditLog audit, org.springframework.context.ApplicationEventPublisher events, ShiftGate shifts, app.galla.common.CustomerAccounts accounts) { this.repo = repo; this.audit = audit; this.events = events; this.shifts = shifts; this.accounts = accounts; }
  private static ApiException unprocessable(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }

  @Override @Transactional public BillView pay(UUID t, UUID user, UUID billId, PaymentIn in) {
    var bill = repo.lockBill(t, billId).orElseThrow(() -> ApiException.notFound("Bill"));
    if ("VOID".equals(bill.status())) throw ApiException.conflict("BILL_VOID", "A void bill cannot take payments");
    if ("PAID".equals(bill.status())) throw ApiException.conflict("BILL_ALREADY_PAID", "This bill is already fully paid");
    if ("UPI".equals(in.method())) throw unprocessable("UPI_USE_QR", "Take UPI payments with the UPI QR on the bill: the guest scans it and you confirm when the money arrives");
    var amount = Money.round(new BigDecimal(in.amount()));
    if (amount.signum() <= 0) throw unprocessable("AMOUNT_INVALID", "Amount must be greater than zero");
    var paid = repo.paidSoFar(t, billId);
    var remaining = bill.grandTotal().subtract(paid);
    if (amount.compareTo(remaining) > 0) throw unprocessable("AMOUNT_EXCEEDS_REMAINING", "Amount is more than the " + Money.round(remaining).toPlainString() + " still due");
    var tip = Tips.check(repo, t, bill.outletId(), in.tipAmount(), in.tipStaffId());
    boolean account = "ON_ACCOUNT".equals(in.method()) || "LOYALTY".equals(in.method());
    UUID customer = null; Integer points = null;
    if (account) {
      customer = repo.order(t, bill.orderId()).map(BillingRepository.OrderRow::customerId).orElse(null);
      if (customer == null) throw unprocessable("CUSTOMER_REQUIRED", "Add the customer to this order first");
      if (tip.amount().signum() > 0) throw unprocessable("TIP_NOT_ALLOWED", "A tip cannot be added to a payment on account or with points");
      if (in.tenderedAmount() != null) throw unprocessable("TENDERED_CASH_ONLY", "Cash given only applies to cash payments");
      points = accounts.validate(t, billId, customer, in.method(), amount, bill.grandTotal());
    }
    var owed = amount.add(tip.amount());                                  // what the guest hands over: the bill part plus the tip
    BigDecimal tendered = null, change = null;
    if ("CASH".equals(in.method())) {
      tendered = in.tenderedAmount() == null ? owed : Money.round(new BigDecimal(in.tenderedAmount()));
      if (tendered.compareTo(owed) < 0) throw unprocessable("TENDERED_TOO_LOW", "The cash given is less than the amount being paid" + (tip.amount().signum() > 0 ? " plus the tip" : ""));
      change = tendered.subtract(owed);
    } else if (in.tenderedAmount() != null) throw unprocessable("TENDERED_CASH_ONLY", "Cash given only applies to cash payments");
    var ref = in.reference() == null || in.reference().isBlank() ? null : in.reference().trim();
    var shift = shifts.forPayment(t, bill.outletId(), user).orElse(null);   // the cashier's open shift; 409 SHIFT_REQUIRED when the outlet insists on one
    var id = repo.insertPayment(t, new NewPayment(bill.outletId(), billId, in.method(), amount, tendered, change, ref, user, shift, tip.amount(), tip.staff(), customer, points));
    if (account) accounts.post(t, user, billId, id, customer, in.method(), amount, points, shift);
    var total = paid.add(amount);
    if (total.compareTo(bill.grandTotal()) == 0) { repo.markPaid(t, billId, total); OrderStatus.recompute(repo, t, bill.orderId()); events.publishEvent(new app.galla.common.BillEvents.BillPaid(t, billId, "BILL_PAID")); }
    else repo.setAmountPaid(t, billId, total);
    audit.record(AuditEvent.tenantUser(t, user, "PAYMENT_RECORDED", "bill", billId, Map.of("billNumber", bill.billNumber(), "method", in.method(), "amount", amount.toPlainString(), "paymentId", id.toString(), "tip", tip.amount().toPlainString())));
    return repo.bill(t, billId).orElseThrow();
  }
}
