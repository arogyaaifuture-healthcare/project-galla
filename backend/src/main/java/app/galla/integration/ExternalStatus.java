package app.galla.integration;
import java.util.EnumSet;
import java.util.Set;

/** Status of an online order in the inbox (plan 27.A.3). Pure rules, no I/O. */
public enum ExternalStatus {
  RECEIVED, NEEDS_MAPPING, MAPPED, ACCEPTED, PREPARING, READY, HANDED_OVER, REJECTED, CANCELLED, EXPIRED;

  /** Orders still waiting for a decision: these carry an accept-by deadline. */
  public static final Set<ExternalStatus> WAITING = EnumSet.of(RECEIVED, NEEDS_MAPPING, MAPPED);

  public boolean waiting() { return WAITING.contains(this); }
  public boolean terminal() { return this == REJECTED || this == HANDED_OVER || this == CANCELLED || this == EXPIRED; }

  private Set<ExternalStatus> next() {
    return switch (this) {
      case RECEIVED -> EnumSet.of(NEEDS_MAPPING, MAPPED, REJECTED, CANCELLED, EXPIRED);
      case NEEDS_MAPPING -> EnumSet.of(MAPPED, REJECTED, CANCELLED, EXPIRED);
      case MAPPED -> EnumSet.of(ACCEPTED, REJECTED, CANCELLED, EXPIRED, NEEDS_MAPPING);
      case ACCEPTED -> EnumSet.of(PREPARING, READY, CANCELLED);
      case PREPARING -> EnumSet.of(READY, CANCELLED);
      case READY -> EnumSet.of(HANDED_OVER, CANCELLED);
      default -> EnumSet.noneOf(ExternalStatus.class);
    };
  }
  /** Moving to the status the order already has is allowed (a replay is a no-op, not an error). */
  public boolean canMoveTo(ExternalStatus to) { return this == to || next().contains(to); }
}
