package app.galla.common;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.List;

/** Money arithmetic helpers (plan section 3): two decimals, HALF_UP, never double. */
public final class Money {
  private Money() {}
  public static final BigDecimal ZERO = new BigDecimal("0.00");

  public static BigDecimal of(String v) { return round(new BigDecimal(v)); }
  public static BigDecimal round(BigDecimal v) { return v.setScale(2, RoundingMode.HALF_UP); }
  public static long toCents(BigDecimal v) { return round(v).movePointRight(2).longValueExact(); }
  public static BigDecimal fromCents(long c) { return BigDecimal.valueOf(c, 2); }

  /**
   * Splits totalCents across weights by largest remainder (ties go to the lower index), so the parts always add up to the total.
   * Mirrors allocate() in tools/reference/bill_calculator.py and billCalculator.mjs.
   */
  public static long[] allocate(long totalCents, long... weights) {
    long[] out = new long[weights.length];
    long wsum = Arrays.stream(weights).sum();
    if (wsum == 0 || totalCents == 0) return out;
    long[] rem = new long[weights.length]; long given = 0;
    for (int i = 0; i < weights.length; i++) {
      BigDecimal exact = BigDecimal.valueOf(totalCents).multiply(BigDecimal.valueOf(weights[i]));
      long floor = exact.divide(BigDecimal.valueOf(wsum), 0, RoundingMode.FLOOR).longValueExact();
      out[i] = floor; given += floor;
      rem[i] = exact.subtract(BigDecimal.valueOf(floor).multiply(BigDecimal.valueOf(wsum))).longValueExact(); // remainder scaled by wsum
    }
    long left = totalCents - given;
    Integer[] order = new Integer[weights.length];
    for (int i = 0; i < order.length; i++) order[i] = i;
    Arrays.sort(order, (x, y) -> rem[x] != rem[y] ? Long.compare(rem[y], rem[x]) : Integer.compare(x, y));
    for (int k = 0; k < left; k++) out[order[k]]++;
    return out;
  }
  public static List<BigDecimal> allocate(BigDecimal total, List<BigDecimal> weights) {
    long[] w = weights.stream().mapToLong(x -> x.movePointRight(2).setScale(0, RoundingMode.HALF_EVEN).longValueExact()).toArray();
    return Arrays.stream(allocate(toCents(total), w)).mapToObj(Money::fromCents).toList();
  }
}
