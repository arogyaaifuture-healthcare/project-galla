package app.galla;
import static org.junit.jupiter.api.Assertions.*;
import app.galla.common.BusinessDate;
import app.galla.common.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class SharedUtilsTest {
  @Test void roundingIsHalfUp() {
    assertEquals(new BigDecimal("2.68"), Money.round(new BigDecimal("2.675")));
    assertEquals(new BigDecimal("0.01"), Money.round(new BigDecimal("0.005")));
    assertEquals(new BigDecimal("-0.01"), Money.round(new BigDecimal("-0.005")));
    assertEquals(1050L, Money.toCents(new BigDecimal("10.5")));
    assertEquals(new BigDecimal("10.50"), Money.fromCents(1050));
  }
  @Test void allocateLargestRemainderTiesToLowerIndex() {
    assertArrayEquals(new long[] {34, 33, 33}, Money.allocate(100, 1, 1, 1));
    assertArrayEquals(new long[] {0, 0}, Money.allocate(0, 1, 1));
    assertArrayEquals(new long[] {0, 0}, Money.allocate(100, 0, 0));
    assertArrayEquals(new long[] {50, 25, 25}, Money.allocate(100, 2, 1, 1));
    assertArrayEquals(new long[] {1, 0, 0}, Money.allocate(1, 1, 1, 1));
  }
  @Test void allocateAlwaysAddsUpToTheTotal() {
    var rnd = new Random(42);
    for (int n = 0; n < 2000; n++) {
      int k = 1 + rnd.nextInt(6); long[] w = new long[k]; long wsum = 0;
      for (int i = 0; i < k; i++) { w[i] = rnd.nextInt(1000); wsum += w[i]; }
      long total = rnd.nextInt(1_000_000);
      long[] out = Money.allocate(total, w);
      long sum = 0; for (long x : out) { assertTrue(x >= 0); sum += x; }
      assertEquals(wsum == 0 ? 0 : total, sum);
    }
  }
  @Test void allocateOnDecimals() {
    assertEquals(List.of(new BigDecimal("3.34"), new BigDecimal("3.33"), new BigDecimal("3.33")), Money.allocate(new BigDecimal("10.00"), List.of(BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE)));
  }
  @Test void businessDateRollsAtDayStartHour() {
    // 2026-03-10 22:30 UTC = 2026-03-11 04:00 IST
    assertEquals(LocalDate.parse("2026-03-11"), BusinessDate.of(Instant.parse("2026-03-10T22:30:00Z"), "Asia/Kolkata", 4));
    // 2026-03-10 21:00 UTC = 2026-03-11 02:30 IST, still yesterday's trading day
    assertEquals(LocalDate.parse("2026-03-10"), BusinessDate.of(Instant.parse("2026-03-10T21:00:00Z"), "Asia/Kolkata", 4));
    assertEquals(LocalDate.parse("2026-03-11"), BusinessDate.of(Instant.parse("2026-03-10T21:00:00Z"), "Asia/Kolkata", 0));
    assertThrows(IllegalArgumentException.class, () -> BusinessDate.of(Instant.now(), "UTC", 24));
  }
}
