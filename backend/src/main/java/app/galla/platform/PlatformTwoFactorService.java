package app.galla.platform;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Authenticator-app (TOTP) second step for platform users, with single-use recovery codes. */
@Service
public class PlatformTwoFactorService {
  public record Status(boolean enabled, boolean available) {}
  public record Setup(String secret, String otpauthUri) {}
  private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";   // no 0/O/1/I
  private final PlatformUserRepository users; private final SecretBox box; private final PasswordEncoder encoder; private final AuditLog audit; private final Clock clock;
  private final SecureRandom random = new SecureRandom();
  PlatformTwoFactorService(PlatformUserRepository users, SecretBox box, PasswordEncoder encoder, AuditLog audit, Clock clock) { this.users = users; this.box = box; this.encoder = encoder; this.audit = audit; this.clock = clock; }

  public Status status(UUID userId) { return new Status(users.twoFactor(userId).enabled(), box.available()); }

  @Transactional public Setup setup(UUID userId) {
    var u = users.findById(userId).orElseThrow(() -> ApiException.notFound("User"));
    if (users.twoFactor(userId).enabled()) throw ApiException.conflict("TWO_FACTOR_ALREADY_ON", "Two-factor sign-in is already on. Turn it off first to set up a new device.");
    String secret = Totp.newSecret();
    users.saveSecret(userId, box.encrypt(secret));
    return new Setup(secret, Totp.uri("Galla", u.email(), secret));
  }

  /** Confirms the first code from the app, switches 2FA on and returns the recovery codes (shown only this once). */
  @Transactional public List<String> enable(UUID userId, String code) {
    var tf = users.twoFactor(userId);
    if (tf.enabled()) throw ApiException.conflict("TWO_FACTOR_ALREADY_ON", "Two-factor sign-in is already on.");
    if (tf.secretEncrypted() == null) throw ApiException.conflict("TWO_FACTOR_NOT_STARTED", "Start the setup first.");
    long step = Totp.verify(box.decrypt(tf.secretEncrypted()), clean(code), Totp.stepAt(clock.instant().getEpochSecond()), -1);
    if (step < 0) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_CODE", "That code is not correct. Check the time on your phone and try the next code.");
    var codes = new ArrayList<String>(); var hashes = new ArrayList<String>();
    for (int i = 0; i < 8; i++) { String c = newRecoveryCode(); codes.add(c); hashes.add(hash(c)); }
    users.enableTwoFactor(userId, step, hashes);
    audit.record(AuditEvent.platformUser(null, userId, "TWO_FACTOR_ENABLED", "platform_user", userId, Map.of(), null));
    return codes;
  }

  @Transactional public void disable(UUID userId, String password, String code) {
    var u = users.findById(userId).orElseThrow(() -> ApiException.notFound("User"));
    if (!users.twoFactor(userId).enabled()) return;
    // accounts created from GALLA_SUPER_ADMIN_EMAIL have no password they know; for them the authenticator/recovery code is the proof
    if (password != null && !password.isBlank() && !encoder.matches(password, u.passwordHash())) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_CREDENTIALS", "Password is incorrect");
    if (!accept(userId, code)) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_CODE", "That code is not correct.");
    users.disableTwoFactor(userId);
    audit.record(AuditEvent.platformUser(null, userId, "TWO_FACTOR_DISABLED", "platform_user", userId, Map.of(), null));
  }

  /** True if the code is a valid, unused authenticator code or an unused recovery code. */
  boolean accept(UUID userId, String raw) {
    String code = clean(raw); var tf = users.twoFactor(userId);
    if (!tf.enabled() || tf.secretEncrypted() == null) return false;
    if (code.matches("^\\d{6}$")) {
      long step = Totp.verify(box.decrypt(tf.secretEncrypted()), code, Totp.stepAt(clock.instant().getEpochSecond()), tf.lastStep());
      return step >= 0 && users.advanceStep(userId, step);
    }
    return users.useRecoveryCode(userId, hash(code));
  }

  private static String clean(String s) { return s == null ? "" : s.replaceAll("[\\s-]", "").toUpperCase(); }
  private String newRecoveryCode() { StringBuilder sb = new StringBuilder(); for (int i = 0; i < 10; i++) sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length()))); return sb.substring(0, 5) + "-" + sb.substring(5); }
  private static String hash(String normalised) {
    try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(clean(normalised).getBytes(StandardCharsets.UTF_8))); } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
  }
}
