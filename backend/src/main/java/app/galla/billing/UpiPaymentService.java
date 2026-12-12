package app.galla.billing;
import app.galla.billing.BillingDtos.*;
import java.util.UUID;

/** Plan 9.2: the manual UPI flow. A QR for the balance is shown, the guest pays, and the cashier confirms after seeing the credit. */
public interface UpiPaymentService {
  UpiQr createQr(UUID tenant, UUID user, UUID bill, UUID paymentAccountId, String tipAmount, UUID tipStaff);
  BillView confirm(UUID tenant, UUID user, UUID payment, String reference);
  BillView cancel(UUID tenant, UUID user, UUID payment);
}
