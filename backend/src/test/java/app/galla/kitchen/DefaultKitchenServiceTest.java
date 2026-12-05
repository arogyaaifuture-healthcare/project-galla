package app.galla.kitchen;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.util.List;
import java.util.UUID;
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

  @Test void linesMoveForwardOneStepBackOneStepOrStraightFromNewToReady() {
    assertTrue(DefaultKitchenService.allowed("NEW", "PREPARING"));
    assertTrue(DefaultKitchenService.allowed("PREPARING", "READY"));
    assertTrue(DefaultKitchenService.allowed("READY", "SERVED"));
    assertTrue(DefaultKitchenService.allowed("NEW", "READY"));
    assertTrue(DefaultKitchenService.allowed("READY", "PREPARING"));
    assertTrue(DefaultKitchenService.allowed("SERVED", "READY"));
    assertFalse(DefaultKitchenService.allowed("NEW", "SERVED"));
    assertFalse(DefaultKitchenService.allowed("PREPARING", "SERVED"));
    assertFalse(DefaultKitchenService.allowed("SERVED", "NEW"));
    assertFalse(DefaultKitchenService.allowed("NEW", "NEW"));
    assertFalse(DefaultKitchenService.allowed("NEW", "BOGUS"));
  }

  @Test void aTicketIsDoneOnlyWhenEveryLineIsReadyOrServed() {
    var ready = new KitchenDtos.Item(UUID.randomUUID(), "A", "1", null, List.of(), "READY");
    var served = new KitchenDtos.Item(UUID.randomUUID(), "B", "1", null, List.of(), "SERVED");
    var cooking = new KitchenDtos.Item(UUID.randomUUID(), "C", "1", null, List.of(), "PREPARING");
    assertEquals("DONE", DefaultKitchenService.cardLevel("LATE", List.of(ready, served)));
    assertEquals("LATE", DefaultKitchenService.cardLevel("LATE", List.of(ready, cooking)));
  }
}
