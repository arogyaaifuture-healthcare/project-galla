package app.galla.coupons;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

/** Used by billing: check a coupon code against a bill, then record its use when the bill is saved. */
public interface CouponRedeemer {
  /**
   * @param subtotal the item total before any discount; {@code forReal} is false for a preview (nothing is created)
   * @param orderCustomerId a customer already attached to the order, or null
   */
  record Request(UUID user, UUID outletId, String code, String orderType, BigDecimal subtotal, UUID orderCustomerId, String customerPhone, String customerName, boolean manualDiscount, boolean complimentary,
      Instant now, ZoneId zone, LocalDate businessDate, boolean forReal) {}
  record Applied(UUID couponId, String code, BigDecimal amount, UUID customerId) {}

  /** The discount this coupon gives on this bill, or a 422 with a COUPON_* code saying why not. */
  Applied evaluate(UUID tenant, Request request);
  /** Stores the redemption. The database re-checks every usage limit under a lock, so two cashiers cannot both take the last use. */
  void redeem(UUID tenant, Applied applied, UUID outletId, UUID billId, LocalDate businessDate);
}
