package app.galla.billing;
import app.galla.billing.BillingDtos.*;
import java.util.List;
import java.util.UUID;
public interface BillingService {
  /** {@code user} is who is asking: coupon code guessing is slowed down per user. */
  BillPreview preview(UUID tenant, UUID user, UUID order, BillIn in);
  /** Generates a bill for the chosen (or all) unbilled lines. A discount above the cashier's limit needs a manager approval token. */
  BillView generate(UUID tenant, UUID user, String role, UUID order, BillIn in, String overrideToken);
  BillView get(UUID tenant, UUID bill);
  /** Active staff a guest may tip. */
  List<TipStaffView> tipStaff(UUID tenant);
  List<BillView> forOrder(UUID tenant, UUID order);
  BillView voidBill(UUID tenant, UUID user, String role, UUID bill, String reason);
}
