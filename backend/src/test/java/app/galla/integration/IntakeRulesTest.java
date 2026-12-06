package app.galla.integration;
import static app.galla.integration.IntakeRules.*;
import static app.galla.integration.IntakeRules.Decision.*;
import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import org.junit.jupiter.api.Test;

class IntakeRulesTest {
  @Test void anUnmappedLineOrNoLinesOrOnlyIgnoredLinesNeedsMapping() {
    assertEquals(NEEDS_MAPPING, decide(List.of(), false, true, true));
    assertEquals(NEEDS_MAPPING, decide(List.of(MAPPED, UNMAPPED), false, true, true));
    assertEquals(NEEDS_MAPPING, decide(List.of(IGNORED, IGNORED), false, true, true));
  }
  @Test void ignoredLinesDoNotBlockAnOtherwiseMappedOrder() { assertEquals(MAPPED, decide(List.of(MAPPED, IGNORED), false, false, true)); }
  @Test void autoAcceptNeedsTheSwitchAndAnOpenStore() {
    assertEquals(AUTO_ACCEPT, decide(List.of(MAPPED), false, true, true));
    assertEquals(MAPPED, decide(List.of(MAPPED), false, true, false));
    assertEquals(MAPPED, decide(List.of(MAPPED), false, false, true));
  }
  @Test void aPassedDeadlineExpiresAMappedOrderAndBeatsAutoAccept() { assertEquals(EXPIRED, decide(List.of(MAPPED), true, true, true)); }
}
