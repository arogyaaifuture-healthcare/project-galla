package app.galla.integration;
import static app.galla.integration.IntakeRules.decide;
import static org.junit.jupiter.api.Assertions.*;
import app.galla.integration.IntakeRules.Decision;
import java.util.List;
import org.junit.jupiter.api.Test;

class IntakeRulesTest {
  private static final String M = IntakeRules.MAPPED, I = IntakeRules.IGNORED, U = IntakeRules.UNMAPPED;

  @Test void anUnmappedLineOrNoLinesOrOnlyIgnoredLinesNeedsMapping() {
    assertEquals(Decision.NEEDS_MAPPING, decide(List.of(), false, true, true));
    assertEquals(Decision.NEEDS_MAPPING, decide(List.of(M, U), false, true, true));
    assertEquals(Decision.NEEDS_MAPPING, decide(List.of(I, I), false, true, true));
  }
  @Test void ignoredLinesDoNotBlockAnOtherwiseMappedOrder() { assertEquals(Decision.MAPPED, decide(List.of(M, I), false, false, true)); }
  @Test void autoAcceptNeedsTheSwitchAndAnOpenStore() {
    assertEquals(Decision.AUTO_ACCEPT, decide(List.of(M), false, true, true));
    assertEquals(Decision.MAPPED, decide(List.of(M), false, true, false));
    assertEquals(Decision.MAPPED, decide(List.of(M), false, false, true));
  }
  @Test void aPassedDeadlineExpiresAMappedOrderAndBeatsAutoAccept() { assertEquals(Decision.EXPIRED, decide(List.of(M), true, true, true)); }
}
