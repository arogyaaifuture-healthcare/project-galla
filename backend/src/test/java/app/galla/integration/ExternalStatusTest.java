package app.galla.integration;
import static app.galla.integration.ExternalStatus.*;
import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ExternalStatusTest {
  private static final Map<ExternalStatus, List<ExternalStatus>> ALLOWED = Map.of(
      RECEIVED, List.of(NEEDS_MAPPING, MAPPED, REJECTED, CANCELLED, EXPIRED),
      NEEDS_MAPPING, List.of(MAPPED, REJECTED, CANCELLED, EXPIRED),
      MAPPED, List.of(ACCEPTED, REJECTED, CANCELLED, EXPIRED, NEEDS_MAPPING),
      ACCEPTED, List.of(PREPARING, READY, CANCELLED),
      PREPARING, List.of(READY, CANCELLED),
      READY, List.of(HANDED_OVER, CANCELLED));

  @Test void everyMoveMatchesThePlanAndNothingElseIsAllowed() {
    for (var from : ExternalStatus.values()) for (var to : ExternalStatus.values()) {
      boolean expected = from == to || ALLOWED.getOrDefault(from, List.of()).contains(to);
      assertEquals(expected, from.canMoveTo(to), from + " -> " + to);
    }
  }
  @Test void finishedOrdersNeverMoveAndOnlyWaitingOrdersCarryADeadline() {
    for (var s : List.of(REJECTED, HANDED_OVER, CANCELLED, EXPIRED)) { assertTrue(s.terminal()); for (var t : ExternalStatus.values()) assertEquals(s == t, s.canMoveTo(t)); }
    for (var s : ExternalStatus.values()) assertEquals(List.of(RECEIVED, NEEDS_MAPPING, MAPPED).contains(s), s.waiting(), s.name());
    assertFalse(ACCEPTED.terminal());
  }
}
