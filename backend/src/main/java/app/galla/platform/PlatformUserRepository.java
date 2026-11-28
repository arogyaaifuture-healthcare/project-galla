package app.galla.platform;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
public interface PlatformUserRepository {
  record PUser(UUID id, String email, String name, String passwordHash, String role, String status, Instant lockedUntil, boolean totpEnabled) {}
  record TwoFactor(String secretEncrypted, boolean enabled, long lastStep) {}
  Optional<PUser> findByEmail(String email);
  Optional<PUser> findById(UUID id);
  boolean anyExist();
  java.util.List<PUser> list();
  boolean setStatus(UUID id, String status);
  int countActiveSuperAdmins();
  TwoFactor twoFactor(UUID id);
  /** Stores a new (not yet confirmed) seed and forgets any earlier recovery codes. */
  void saveSecret(UUID id, String encrypted);
  void enableTwoFactor(UUID id, long step, java.util.List<String> recoveryHashes);
  void disableTwoFactor(UUID id);
  /** Records that this one-time code was used; false if it (or a later one) already was, so a code cannot be replayed even in a race. */
  boolean advanceStep(UUID id, long step);
  boolean useRecoveryCode(UUID id, String hash);
  UUID create(String email, String name, String passwordHash, String role);
  void recordFailedLogin(UUID id, int max, int lockMinutes);
  void recordSuccessfulLogin(UUID id);
}
