package app.galla.override;
import java.util.UUID;
public interface OverrideService {
  record Issued(String overrideToken, int expiresIn) {}
  void setPin(UUID tenant, UUID user, String pin);
  /** Checks the PIN against the restaurant's managers and returns a single-use token bound to this user and outlet. */
  Issued issue(UUID tenant, UUID user, UUID outlet, String pin);
  /**
   * Approval gate for protected actions. Owners and managers approve themselves; anyone else needs a valid token.
   * Returns the approving user's id (stored with the action); throws 403 OVERRIDE_REQUIRED otherwise.
   */
  UUID approve(UUID tenant, UUID user, String role, UUID outlet, String tokenOrNull);
}
