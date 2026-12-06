package app.galla.integration;
import java.util.List;

/** What to do with an order the moment it is stored (plan 27.A.3 "Intake decision"). Pure rules. */
public final class IntakeRules {
  private IntakeRules() {}
  public enum Decision { NEEDS_MAPPING, EXPIRED, AUTO_ACCEPT, MAPPED }
  public static final String MAPPED = "MAPPED", IGNORED = "IGNORED", UNMAPPED = "UNMAPPED";

  /** @param lineStates one of MAPPED, IGNORED, UNMAPPED per line; an unmapped variant is UNMAPPED (no fallback to the base item). */
  public static Decision decide(List<String> lineStates, boolean deadlinePassed, boolean autoAccept, boolean storeOpen) {
    boolean anyMapped = lineStates.stream().anyMatch(MAPPED::equals);
    boolean anyUnmapped = lineStates.stream().anyMatch(UNMAPPED::equals);
    if (lineStates.isEmpty() || anyUnmapped || !anyMapped) return Decision.NEEDS_MAPPING;
    if (deadlinePassed) return Decision.EXPIRED;
    if (autoAccept && storeOpen) return Decision.AUTO_ACCEPT;
    return Decision.MAPPED;
  }
}
