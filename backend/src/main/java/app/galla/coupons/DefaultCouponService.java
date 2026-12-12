package app.galla.coupons;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.common.Money;
import app.galla.coupons.CouponDtos.*;
import app.galla.coupons.CouponRepository.Coupon;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultCouponService implements CouponService {
  private final CouponRepository repo; private final AuditLog audit;
  DefaultCouponService(CouponRepository repo, AuditLog audit) { this.repo = repo; this.audit = audit; }
  private static ApiException unprocessable(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }

  static CouponView view(Coupon c) {
    return new CouponView(c.id(), c.outletId(), c.code(), c.description(), c.discountType(), Money.round(c.value()).toPlainString(), c.maxDiscount() == null ? null : Money.round(c.maxDiscount()).toPlainString(),
        Money.round(c.minBill()).toPlainString(), c.validFrom(), c.validTo(), c.weekdays(), c.orderTypes(), c.limitTotal(), c.limitPerCustomer(), c.limitPerDay(), c.active(), c.used(), c.createdAt());
  }

  /** Checks the rules the form cannot (cross-field) and turns the input into a Coupon. Weekdays and order types are de-duplicated and sorted. */
  private Coupon build(UUID t, CouponIn in) {
    var value = Money.round(new BigDecimal(in.value()));
    if (value.signum() <= 0) throw unprocessable("COUPON_VALUE_INVALID", "The discount must be more than zero");
    if ("PERCENT".equals(in.discountType()) && value.compareTo(BigDecimal.valueOf(100)) > 0) throw unprocessable("COUPON_VALUE_INVALID", "A percentage cannot be more than 100");
    BigDecimal max = in.maxDiscount() == null || in.maxDiscount().isBlank() ? null : Money.round(new BigDecimal(in.maxDiscount()));
    if (max != null && max.signum() <= 0) throw unprocessable("COUPON_MAX_INVALID", "The maximum discount must be more than zero");
    if (max != null && "AMOUNT".equals(in.discountType())) throw unprocessable("COUPON_MAX_INVALID", "A maximum only applies to percentage coupons");
    var min = in.minBill() == null || in.minBill().isBlank() ? Money.ZERO : Money.round(new BigDecimal(in.minBill()));
    if (in.validFrom() != null && in.validTo() != null && !in.validTo().isAfter(in.validFrom())) throw unprocessable("COUPON_DATES_INVALID", "The end must be after the start");
    var days = new TreeSet<>(in.weekdays() == null || in.weekdays().isEmpty() ? List.of(1, 2, 3, 4, 5, 6, 7) : in.weekdays());
    var types = new TreeSet<>(in.orderTypes() == null || in.orderTypes().isEmpty() ? List.of("DINE_IN", "TAKEAWAY", "DELIVERY") : in.orderTypes());
    if (in.outletId() != null && !repo.outletExists(t, in.outletId())) throw ApiException.notFound("Outlet");
    var desc = in.description() == null || in.description().isBlank() ? null : in.description().trim();
    return new Coupon(null, in.outletId(), in.code().trim(), desc, in.discountType(), value, max, min, in.validFrom(), in.validTo(), new ArrayList<>(days), new ArrayList<>(types),
        in.usageLimitTotal(), in.usageLimitPerCustomer(), in.usageLimitPerDay(), true, 0, null);
  }
  private static Map<String, Object> facts(Coupon c) {
    var m = new LinkedHashMap<String, Object>(); m.put("code", c.code()); m.put("type", c.discountType()); m.put("value", Money.round(c.value()).toPlainString());
    if (c.maxDiscount() != null) m.put("max", Money.round(c.maxDiscount()).toPlainString());
    m.put("minBill", Money.round(c.minBill()).toPlainString()); return m;
  }

  @Override public List<CouponView> list(UUID t, UUID outlet) { return repo.list(t, outlet).stream().map(DefaultCouponService::view).toList(); }
  @Override public CouponView get(UUID t, UUID id) { return view(repo.find(t, id).orElseThrow(() -> ApiException.notFound("Coupon"))); }

  @Override @Transactional public CouponView create(UUID t, UUID user, CouponIn in) {
    var c = build(t, in);
    UUID id;
    try { id = repo.insert(t, c); } catch (DuplicateKeyException e) { throw ApiException.conflict("COUPON_CODE_IN_USE", "A coupon with the code " + c.code() + " already exists"); }
    audit.record(AuditEvent.tenantUser(t, user, "COUPON_CREATED", "coupon", id, facts(c)));
    return get(t, id);
  }

  @Override @Transactional public CouponView update(UUID t, UUID user, UUID id, CouponIn in) {
    var cur = repo.find(t, id).orElseThrow(() -> ApiException.notFound("Coupon"));
    if (!cur.code().equalsIgnoreCase(in.code().trim())) throw unprocessable("COUPON_CODE_LOCKED", "The code cannot be changed because bills already show it. Make a new coupon instead.");
    if (!java.util.Objects.equals(cur.outletId(), in.outletId())) throw unprocessable("COUPON_OUTLET_LOCKED", "A coupon cannot be moved to another outlet. Make a new coupon instead.");
    var c = build(t, in);
    repo.update(t, id, c);
    audit.record(AuditEvent.tenantUser(t, user, "COUPON_UPDATED", "coupon", id, facts(c)));
    return get(t, id);
  }

  @Override @Transactional public CouponView setActive(UUID t, UUID user, UUID id, boolean active) {
    var cur = repo.find(t, id).orElseThrow(() -> ApiException.notFound("Coupon"));
    if (cur.active() != active) {
      repo.setActive(t, id, active);
      audit.record(AuditEvent.tenantUser(t, user, active ? "COUPON_ACTIVATED" : "COUPON_DEACTIVATED", "coupon", id, Map.of("code", cur.code())));
    }
    return get(t, id);
  }
}
