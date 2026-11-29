package app.galla.user;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
/** Port for restaurant user storage. */
public interface UserRepository {
  record Account(UUID id, UUID tenantId, String name, String email, String passwordHash, String role, String status, Instant lockedUntil, String tenantStatus, boolean mustChangePassword) {}
  Optional<Account> findByEmail(String email);
  Optional<Account> findById(UUID id);
  /** Addresses of the active owners of a restaurant; billing and trial notices go to them. */
  java.util.List<String> activeOwnerEmails(UUID tenantId);
  record Member(UUID id, String name, String email, String phone, String role, String status, Instant lastLoginAt) {}
  List<Member> list(UUID tenantId);
  Optional<Member> findMember(UUID tenantId, UUID id);
  Member create(UUID tenantId, String name, String email, String phone, String role, String passwordHash);
  Optional<Member> update(UUID tenantId, UUID id, String nameOrNull, String roleOrNull, String statusOrNull);
  /** The user chose this password: clears the must-change flag. */
  void setPassword(UUID tenantId, UUID id, String passwordHash);
  /** An administrator set this password: the user must replace it at the next sign-in. */
  void setTemporaryPassword(UUID tenantId, UUID id, String passwordHash);
  record Gate(boolean active, boolean mustChangePassword) {}
  /** One cheap lookup per request: may this user still act, and must they change their password first. */
  Gate gate(UUID userId);
  int countActive(UUID tenantId);
  int countActiveWithRole(UUID tenantId, String role);
  boolean isActive(UUID userId);
  void recordFailedLogin(UUID id, int maxAttempts, int lockMinutes);
  void recordSuccessfulLogin(UUID id);
}
