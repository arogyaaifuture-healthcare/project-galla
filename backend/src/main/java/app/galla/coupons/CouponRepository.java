package app.galla.coupons;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Storage port for coupons and their redemptions. Every method is tenant-scoped. */
public interface CouponRepository {
  record Coupon(UUID id, UUID outletId, String code, String description, String discountType, BigDecimal value, BigDecimal maxDiscount, BigDecimal minBill, Instant validFrom, Instant validTo,
      List<Integer> weekdays, List<String> orderTypes, Integer limitTotal, Integer limitPerCustomer, Integer limitPerDay, boolean active, int used, Instant createdAt) {}

  boolean outletExists(UUID tenant, UUID outlet);
  /** Throws DuplicateKeyException when the code is already used in this tenant (case-insensitive). */
  UUID insert(UUID tenant, Coupon c);
  void update(UUID tenant, UUID id, Coupon c);
  void setActive(UUID tenant, UUID id, boolean active);
  Optional<Coupon> find(UUID tenant, UUID id);
  Optional<Coupon> findByCode(UUID tenant, String code);
  List<Coupon> list(UUID tenant, UUID outlet);

  int activeTotal(UUID tenant, UUID coupon);
  int activeToday(UUID tenant, UUID coupon, UUID outlet, LocalDate businessDate);
  int activeForCustomer(UUID tenant, UUID coupon, UUID customer);
  Optional<UUID> customerByPhone(UUID tenant, String phone);
  UUID ensureCustomer(UUID tenant, String phone, String name);
  void insertRedemption(UUID tenant, UUID coupon, UUID outlet, UUID bill, UUID customer, LocalDate businessDate, BigDecimal amount);
}
