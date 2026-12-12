package app.galla.coupons;

import app.galla.coupons.CouponDtos.*;
import java.util.List;
import java.util.UUID;

/** Owner/manager side: create, change and switch off coupons. */
public interface CouponService {
  List<CouponView> list(UUID tenant, UUID outlet);
  CouponView get(UUID tenant, UUID id);
  CouponView create(UUID tenant, UUID user, CouponIn in);
  CouponView update(UUID tenant, UUID user, UUID id, CouponIn in);
  CouponView setActive(UUID tenant, UUID user, UUID id, boolean active);
}
