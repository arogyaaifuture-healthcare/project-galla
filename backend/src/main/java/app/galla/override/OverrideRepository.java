package app.galla.override;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
/** Storage port for manager PINs and single-use approval tokens. */
public interface OverrideRepository {
  record PinState(int failedAttempts, Instant lockedUntil) {}
  record Approver(UUID id, String pinHash) {}
  boolean outletBelongsToTenant(UUID tenant, UUID outlet);
  void setPin(UUID tenant, UUID user, String pinHash);
  Optional<PinState> pinState(UUID tenant, UUID user);
  /** Active owners/managers of the restaurant that have a PIN. */
  List<Approver> approvers(UUID tenant);
  /** Counts a wrong PIN; at maxAttempts the requester is locked for lockSeconds and the counter resets. */
  void recordFailure(UUID user, int maxAttempts, int lockSeconds);
  void clearFailures(UUID user);
  void saveToken(UUID tenant, UUID outlet, UUID requestedBy, UUID approver, String tokenHash, Instant expiresAt);
  /** Marks the token used and returns its approver, only if it is unused, unexpired and bound to this requester and outlet. */
  Optional<UUID> consumeToken(UUID tenant, UUID outlet, UUID requestedBy, String tokenHash);
}
