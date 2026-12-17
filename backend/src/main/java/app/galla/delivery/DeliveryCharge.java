package app.galla.delivery;

import app.galla.common.ApiException;
import app.galla.common.Money;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import org.springframework.http.HttpStatus;

/** The delivery-charge rules of plan section 20.2 as plain arithmetic: no database, easy to test. */
final class DeliveryCharge {
  private DeliveryCharge() {}
  static final double EARTH_KM = 6371.0;

  record Rules(String mode, BigDecimal flat, BigDecimal freeAbove, BigDecimal maxRadiusKm, BigDecimal factor) {}
  record Slab(BigDecimal fromKm, BigDecimal toKm, BigDecimal charge) {}
  record Quote(BigDecimal distanceKm, BigDecimal charge, String reason) {}

  static double haversineKm(double lat1, double lng1, double lat2, double lng2) {
    double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2), dp = p2 - p1, dl = Math.toRadians(lng2 - lng1);
    double a = Math.sin(dp / 2) * Math.sin(dp / 2) + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
    return 2 * EARTH_KM * Math.asin(Math.min(1, Math.sqrt(a)));
  }

  /** Straight-line distance times the road factor, to two decimals, half up. */
  static BigDecimal distanceKm(double lat1, double lng1, double lat2, double lng2, BigDecimal factor) {
    return BigDecimal.valueOf(haversineKm(lat1, lng1, lat2, lng2)).multiply(factor).setScale(2, RoundingMode.HALF_UP);
  }

  /** First match wins: manager override, no charge, out of range, free above, then flat or slab. distanceKm may be null when no pin was dropped. */
  static Quote quote(Rules r, List<Slab> slabs, BigDecimal distanceKm, BigDecimal subtotalAfterDiscount, BigDecimal override) {
    if (override != null) return new Quote(distanceKm, Money.round(override), "Set by a manager");
    if ("NONE".equals(r.mode())) return new Quote(distanceKm, Money.ZERO, "No delivery charge");
    if (r.maxRadiusKm() != null && distanceKm != null && distanceKm.compareTo(r.maxRadiusKm()) > 0) throw outOfRange(r.maxRadiusKm());
    if (r.freeAbove() != null && subtotalAfterDiscount != null && subtotalAfterDiscount.compareTo(r.freeAbove()) >= 0)
      return new Quote(distanceKm, Money.ZERO, "Free delivery above " + r.freeAbove().stripTrailingZeros().toPlainString());
    if ("FLAT".equals(r.mode())) return new Quote(distanceKm, Money.round(r.flat()), "Flat charge");
    if (distanceKm == null) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "DELIVERY_DISTANCE_UNKNOWN", "Drop a map pin or enter the location so the distance can be worked out, or ask a manager to set the charge");
    for (var s : slabs) if (distanceKm.compareTo(s.fromKm()) > 0 && distanceKm.compareTo(s.toKm()) <= 0)
      return new Quote(distanceKm, Money.round(s.charge()), "Slab " + s.fromKm().stripTrailingZeros().toPlainString() + " to " + s.toKm().stripTrailingZeros().toPlainString() + " km");
    throw outOfRange(slabs.isEmpty() ? null : slabs.get(slabs.size() - 1).toKm());
  }

  private static ApiException outOfRange(BigDecimal km) {
    return ApiException.conflict("OUT_OF_DELIVERY_RANGE", km == null ? "This address is outside the delivery area" : "Outside the delivery radius (" + km.stripTrailingZeros().toPlainString() + " km). A manager can set the charge.");
  }
}
