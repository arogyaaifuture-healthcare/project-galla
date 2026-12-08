package app.galla.auth;
import jakarta.validation.constraints.*;
import java.util.UUID;
public final class AuthDtos {
  private AuthDtos() {}
  public record RegisterRequest(
      @NotBlank @Size(max = 120) String restaurantName,
      @NotBlank @Size(max = 120) String ownerName,
      @NotBlank @Email @Size(max = 200) String email,
      @NotBlank @Size(min = 10, max = 100, message = "Password must be 10 to 100 characters") String password) {}
  public record LoginRequest(@NotBlank @Email String email, @NotBlank String password, @Pattern(regexp = "OWNER|MANAGER|CASHIER|CAPTAIN|KITCHEN|RIDER|INVENTORY|ACCOUNTANT") String role) {}
  public record UserView(UUID id, UUID tenantId, String name, String email, String role, boolean mustChangePassword) {}
  public record ChangePasswordRequest(@NotBlank String currentPassword, @NotBlank @Size(min = 10, max = 100, message = "Password must be 10 to 100 characters") String newPassword) {}
  public record PasswordResetRequest(@NotBlank @Email @Size(max = 200) String email) {}
  public record PasswordResetConfirm(@NotBlank @Email @Size(max = 200) String email, @NotBlank @Pattern(regexp = "\\d{6}", message = "The code has 6 digits") String code,
      @NotBlank @Size(min = 10, max = 100, message = "Password must be 10 to 100 characters") String newPassword) {}
  /** Answer to a registration that must wait for the super admin; no session is started. */
  public record PendingRegistration(String status, String message) {}
  public record TokenResponse(String accessToken, long expiresInSeconds, UserView user) {}
  /** Body for the client plus the refresh token that the controller puts in an HttpOnly cookie (never in the body). */
  public record AuthResult(TokenResponse body, String refreshToken) {}
  /** Either a signed-in session (approval not required) or a pending notice. */
  public record RegisterOutcome(AuthResult session, PendingRegistration pending) {}
}
