package app.galla.billing;
import app.galla.billing.BillingDtos.*;
import java.util.UUID;
public interface PaymentService {
  /** Records one payment (cash with change, card, ...). Partial payments are fine; the bill becomes PAID when the payments add up to the grand total. */
  BillView pay(UUID tenant, UUID user, UUID bill, PaymentIn in);
}
