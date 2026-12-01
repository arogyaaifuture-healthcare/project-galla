package app.galla.override;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultOverrideService implements OverrideService {
  static final int MAX_ATTEMPTS = 5, LOCK_SECONDS = 30, TTL_SECONDS = 120;
  private final OverrideRepository repo; private final PasswordEncoder encoder; private final AuditLog audit; private final Clock clock;
  private final SecureRandom random = new SecureRandom();
  DefaultOverrideService(OverrideRepository repo, PasswordEncoder encoder, AuditLog audit, Clock clock) { this.repo = repo; this.encoder = encoder; this.audit = audit; this.clock = clock; }

  static String hash(String token) {
    try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8))); }
    catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
  }
  private static ApiException required() { return new ApiException(HttpStatus.FORBIDDEN, "OVERRIDE_REQUIRED", "A manager approval is required for this action"); }

  @Override @Transactional public void setPin(UUID t, UUID user, String pin) {
    repo.setPin(t, user, encoder.encode(pin));
    audit.record(AuditEvent.tenantUser(t, user, "OVERRIDE_PIN_SET", "user", user, Map.of()));
  }

  /** A wrong PIN is recorded in its own transaction path: this method is not rolled back when it throws, so the counter sticks. */
  @Override public Issued issue(UUID t, UUID user, UUID outlet, String pin) {
    if (!repo.outletBelongsToTenant(t, outlet)) throw ApiException.notFound("Outlet");
    var state = repo.pinState(t, user).orElseThrow(() -> ApiException.notFound("User"));
    if (state.lockedUntil() != null && state.lockedUntil().isAfter(clock.instant()))
      throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "PIN_LOCKED", "Too many wrong PINs. Try again in 30 seconds.");
    UUID approver = null;
    for (var a : repo.approvers(t)) if (encoder.matches(pin, a.pinHash())) { approver = a.id(); break; }
    if (approver == null) {
      repo.recordFailure(user, MAX_ATTEMPTS, LOCK_SECONDS);
      audit.record(AuditEvent.tenantUser(t, user, "OVERRIDE_PIN_FAILED", "user", user, Map.of("outlet", outlet.toString())));
      throw new ApiException(HttpStatus.FORBIDDEN, "PIN_INVALID", "Incorrect PIN");
    }
    repo.clearFailures(user);
    var raw = new byte[32]; random.nextBytes(raw);
    var token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    repo.saveToken(t, outlet, user, approver, hash(token), clock.instant().plus(Duration.ofSeconds(TTL_SECONDS)));
    audit.record(AuditEvent.tenantUser(t, user, "OVERRIDE_TOKEN_ISSUED", "user", approver, Map.of("outlet", outlet.toString())));
    return new Issued(token, TTL_SECONDS);
  }

  @Override @Transactional public UUID approve(UUID t, UUID user, String role, UUID outlet, String token) {
    if ("OWNER".equals(role) || "MANAGER".equals(role)) return user;
    if (token == null || token.isBlank()) throw required();
    return repo.consumeToken(t, outlet, user, hash(token.trim())).orElseThrow(DefaultOverrideService::required);
  }
}
