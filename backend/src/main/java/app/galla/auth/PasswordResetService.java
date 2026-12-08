package app.galla.auth;
/** Forgotten-password recovery for restaurant users: a code is emailed, then exchanged for a new password. */
public interface PasswordResetService {
  /** Always returns normally, so the caller cannot tell a known address from an unknown one. */
  void request(String email);
  /** Sets the new password when the code is right; every older session ends and the user signs in again with the new password. */
  void confirm(String email, String code, String newPassword);
}
