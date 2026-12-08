package app.galla.auth;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
/** Port for the emailed one-time codes that let a restaurant user choose a new password. */
public interface PasswordResetRepository {
  record Code(UUID id, String hash, int attempts) {}
  Optional<Instant> lastCreatedAt(UUID userId);
  /** Retires every unused code of the user and stores the new one. */
  void replace(UUID userId, String hash, Instant expiresAt);
  Optional<Code> active(UUID userId, Instant now);
  /** Adds one wrong attempt and returns the new total. */
  int addFailure(UUID id);
  /** True exactly once per code: a second use of the same code finds it already consumed. */
  boolean consume(UUID id);
  void deleteOlderThan(UUID userId, Instant cutoff);
}
