package app.galla.kitchen;
import static org.junit.jupiter.api.Assertions.assertEquals;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class DefaultKitchenServiceTest {
  @Test void cardColoursFollowTheStationLimits() {
    assertEquals("NORMAL", DefaultKitchenService.level(Duration.ZERO, 10, 20));
    assertEquals("NORMAL", DefaultKitchenService.level(Duration.ofMinutes(9).plusSeconds(59), 10, 20));
    assertEquals("WARN", DefaultKitchenService.level(Duration.ofMinutes(10), 10, 20));
    assertEquals("WARN", DefaultKitchenService.level(Duration.ofMinutes(20), 10, 20), "exactly at the late limit is still a warning");
    assertEquals("LATE", DefaultKitchenService.level(Duration.ofMinutes(20).plusSeconds(1), 10, 20));
    assertEquals("WARN", DefaultKitchenService.level(Duration.ofMinutes(5), 5, 8), "a station can have its own limits");
  }
}
