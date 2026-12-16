package app.galla.common;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

/** What billing asks the delivery module: is there a delivery charge to put on this order's bill? */
public interface DeliveryCharges {
  /** A charge to add as its own bill line; taxed with taxProfileId when that is not null. */
  record Applied(BigDecimal amount, UUID taxProfileId, String note) {}

  /**
   * Empty when the order has no delivery, comes from a partner platform, already carries the charge on another bill,
   * or the charge is zero. Refuses (409 OUT_OF_DELIVERY_RANGE, 422 DELIVERY_DISTANCE_UNKNOWN) when a charge cannot be worked out.
   */
  Optional<Applied> forOrder(UUID tenant, UUID orderId, BigDecimal subtotalAfterDiscount);
}
