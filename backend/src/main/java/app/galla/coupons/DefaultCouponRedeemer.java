package app.galla.coupons;

import app.galla.common.ApiException;
import app.galla.common.Money;
import app.galla.coupons.CouponRepository.Coupon;
import app.galla.whatsapp.PhoneNumbers;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** The rules of tools/reference/coupon.py, in the same order, so the first reason given is always the same one. */
@Service
class DefaultCouponRedeemer implements CouponRedeemer {
  private static final Map<String, String> WORDS = Map.ofEntries(
      Map.entry("COUPON_NOT_FOUND", "This coupon code does not exist"), Map.entry("COUPON_INACTIVE", "This coupon is switched off"),
      Map.entry("COUPON_NC_BILL", "A complimentary bill cannot take a coupon"), Map.entry("COUPON_NOT_STACKABLE", "A bill can have a discount or a coupon, not both. Remove the discount first."),
      Map.entry("COUPON_WRONG_OUTLET", "This coupon is not valid at this outlet"), Map.entry("COUPON_NOT_YET_VALID", "This coupon is not valid yet"), Map.entry("COUPON_EXPIRED", "This coupon has expired"),
      Map.entry("COUPON_WEEKDAY", "This coupon is not valid today"), Map.entry("COUPON_ORDER_TYPE", "This coupon is not valid for this kind of order"),
      Map.entry("COUPON_MIN_BILL", "The bill is below the minimum this coupon needs"), Map.entry("COUPON_CUSTOMER_REQUIRED", "This coupon is limited per guest, so enter the guest's phone number on the bill"),
      Map.entry("COUPON_LIMIT_TOTAL", "This coupon has been used the most times it allows"), Map.entry("COUPON_LIMIT_DAY", "This coupon has reached its limit for today"),
      Map.entry("COUPON_LIMIT_CUSTOMER", "This guest has already used this coupon the most times it allows"), Map.entry("COUPON_NO_DISCOUNT", "This coupon would give no discount on this bill"));

  private final CouponRepository repo; private final CouponRateLimit limit;
  DefaultCouponRedeemer(CouponRepository repo, CouponRateLimit limit) { this.repo = repo; this.limit = limit; }

  static ApiException refusal(String code) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, WORDS.getOrDefault(code, "This coupon cannot be used")); }

  /** PERCENT is rounded to paise, then capped by the maximum, then by the bill; the result goes to the bill engine as a flat amount. */
  static BigDecimal amount(Coupon c, BigDecimal subtotal) {
    var d = "PERCENT".equals(c.discountType()) ? Money.round(subtotal.multiply(c.value()).divide(BigDecimal.valueOf(100), 2, java.math.RoundingMode.HALF_UP)) : Money.round(c.value());
    if (c.maxDiscount() != null) d = d.min(c.maxDiscount());
    return d.min(subtotal);
  }

  @Override public Applied evaluate(UUID t, Request r) {
    var key = r.user() + "";
    limit.ensureAllowed(key);
    var code = r.code() == null ? "" : r.code().trim();
    var c = code.isEmpty() ? null : repo.findByCode(t, code).orElse(null);
    if (c == null) { limit.miss(key); throw refusal("COUPON_NOT_FOUND"); }
    if (!c.active()) throw refusal("COUPON_INACTIVE");
    if (r.complimentary()) throw refusal("COUPON_NC_BILL");
    if (r.manualDiscount()) throw refusal("COUPON_NOT_STACKABLE");
    if (c.outletId() != null && !c.outletId().equals(r.outletId())) throw refusal("COUPON_WRONG_OUTLET");
    if (c.validFrom() != null && r.now().isBefore(c.validFrom())) throw refusal("COUPON_NOT_YET_VALID");
    if (c.validTo() != null && !r.now().isBefore(c.validTo())) throw refusal("COUPON_EXPIRED");   // the end moment itself is already too late
    if (!c.weekdays().contains(r.now().atZone(r.zone()).getDayOfWeek().getValue())) throw refusal("COUPON_WEEKDAY");
    if (!c.orderTypes().contains(r.orderType())) throw refusal("COUPON_ORDER_TYPE");
    if (r.subtotal().compareTo(c.minBill()) < 0) throw refusal("COUPON_MIN_BILL");
    UUID customer = r.orderCustomerId();
    if (c.limitPerCustomer() != null && customer == null) {
      var phone = r.customerPhone() == null ? null : PhoneNumbers.normalize(r.customerPhone(), "IN").e164();
      if (phone == null) throw refusal("COUPON_CUSTOMER_REQUIRED");
      customer = r.forReal() ? repo.ensureCustomer(t, phone, r.customerName() == null || r.customerName().isBlank() ? "Guest" : r.customerName().trim()) : repo.customerByPhone(t, phone).orElse(null);
    }
    if (c.limitTotal() != null && repo.activeTotal(t, c.id()) >= c.limitTotal()) throw refusal("COUPON_LIMIT_TOTAL");
    if (c.limitPerDay() != null && repo.activeToday(t, c.id(), r.outletId(), r.businessDate()) >= c.limitPerDay()) throw refusal("COUPON_LIMIT_DAY");
    if (c.limitPerCustomer() != null && customer != null && repo.activeForCustomer(t, c.id(), customer) >= c.limitPerCustomer()) throw refusal("COUPON_LIMIT_CUSTOMER");
    var amount = amount(c, r.subtotal());
    if (amount.signum() <= 0) throw refusal("COUPON_NO_DISCOUNT");
    return new Applied(c.id(), c.code(), amount, customer);
  }

  @Override public void redeem(UUID t, Applied a, UUID outletId, UUID billId, LocalDate businessDate) {
    try { repo.insertRedemption(t, a.couponId(), outletId, billId, a.customerId(), businessDate, a.amount()); }
    catch (DataIntegrityViolationException e) {
      // the database checks every limit again under a lock on the coupon: if another cashier took the last use meanwhile, it says which limit
      var msg = String.valueOf(e.getMostSpecificCause().getMessage());
      for (var k : WORDS.keySet()) if (msg.contains(k)) throw refusal(k);
      throw e;
    }
  }
}
