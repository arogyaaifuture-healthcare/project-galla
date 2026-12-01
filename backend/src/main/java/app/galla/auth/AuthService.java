package app.galla.auth;
import app.galla.auth.AuthDtos.*;
public interface AuthService {
  /** Creates the restaurant. If the super admin must approve new restaurants (the default) the result is "pending" and nobody is signed in. */
  RegisterOutcome register(RegisterRequest request, String userAgent);
  /** Creates an already-approved restaurant with its free trial and signs the owner in (demo data and tests; never exposed over HTTP). */
  AuthResult registerApproved(RegisterRequest request, String userAgent);
  AuthResult login(LoginRequest request, String userAgent);
  AuthResult refresh(String refreshToken, String userAgent);
  void logout(String refreshToken);
  /** Signs the user in again with a new password (all older sessions end). */
  AuthResult changePassword(java.util.UUID userId, java.util.UUID tenantId, String currentPassword, String newPassword, String userAgent);
  UserView me(java.util.UUID userId, java.util.UUID tenantId);
}
