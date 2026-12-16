package app.galla.delivery;

import static org.junit.jupiter.api.Assertions.*;

import app.galla.common.ApiException;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class DeliveryChargeTest {
  private static BigDecimal d(String s) { return new BigDecimal(s); }
  private static final List<DeliveryCharge.Slab> SLABS = List.of(new DeliveryCharge.Slab(d("0"), d("3"), d("30")), new DeliveryCharge.Slab(d("3"), d("6"), d("50")), new DeliveryCharge.Slab(d("6"), d("10"), d("80")));
  private static DeliveryCharge.Rules slabs(String freeAbove, String radius) { return new DeliveryCharge.Rules("DISTANCE_SLABS", BigDecimal.ZERO, freeAbove == null ? null : d(freeAbove), radius == null ? null : d(radius), d("1.00")); }
  private static String charge(DeliveryCharge.Rules r, String km, String subtotal, String override) {
    return DeliveryCharge.quote(r, SLABS, km == null ? null : d(km), d(subtotal), override == null ? null : d(override)).charge().toPlainString();
  }

  @Test void oneDegreeOfLongitudeOnTheEquatorIs111Point19Km() { assertEquals(d("111.19"), DeliveryCharge.distanceKm(0, 0, 0, 1, d("1.00"))); }
  @Test void theRoadFactorMultipliesTheStraightLine() { assertEquals(d("166.79"), DeliveryCharge.distanceKm(0, 0, 0, 1, d("1.50"))); }

  @Test void slabBoundariesBelongToTheLowerBand() {
    var r = slabs(null, null);
    assertEquals("30.00", charge(r, "3.00", "100", null)); assertEquals("50.00", charge(r, "3.01", "100", null)); assertEquals("80.00", charge(r, "10.00", "100", null));
    assertEquals("30.00", charge(r, "0.01", "100", null));
  }
  @Test void beyondTheLastBandIsOutOfRange() { assertEquals("OUT_OF_DELIVERY_RANGE", assertThrows(ApiException.class, () -> charge(slabs(null, null), "10.01", "100", null)).code()); }
  @Test void unknownDistanceIsRefusedForSlabsButNotForFlat() {
    assertEquals("DELIVERY_DISTANCE_UNKNOWN", assertThrows(ApiException.class, () -> charge(slabs(null, null), null, "100", null)).code());
    assertEquals("40.00", DeliveryCharge.quote(new DeliveryCharge.Rules("FLAT", d("40"), null, null, d("1.00")), List.of(), null, d("100"), null).charge().toPlainString());
  }
  @Test void freeAboveIsInclusiveAndBeatsTheSlab() { var r = slabs("500", null); assertEquals("0.00", charge(r, "4", "500.00", null)); assertEquals("50.00", charge(r, "4", "499.99", null)); }
  @Test void maxRadiusRefusesFurtherAddresses() { var r = slabs(null, "5"); assertEquals("50.00", charge(r, "5.00", "100", null)); assertEquals("OUT_OF_DELIVERY_RANGE", assertThrows(ApiException.class, () -> charge(r, "5.01", "100", null)).code()); }
  @Test void aManagersOverrideWinsOverEverything() { var r = slabs("100", "5"); assertEquals("25.00", charge(r, "9", "1000", "25")); assertEquals("0.00", charge(r, "9", "10", "0")); }
  @Test void modeNoneIsAlwaysFree() { assertEquals("0.00", DeliveryCharge.quote(new DeliveryCharge.Rules("NONE", BigDecimal.ZERO, null, null, d("1.00")), List.of(), d("99"), d("1"), null).charge().toPlainString()); }
}
