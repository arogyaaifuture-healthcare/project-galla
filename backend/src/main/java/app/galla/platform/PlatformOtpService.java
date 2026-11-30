package app.galla.platform;
import app.galla.common.ApiException;
import app.galla.notify.EmailSender;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Passwordless sign-in for platform users: a 6-digit code is emailed to the address on file and exchanged for a session.
 * Requesting a code never reveals whether the address exists. A code lives 10 minutes, allows 5 wrong tries and works once.
 */
@Service
public class PlatformOtpService {
  private static final Logger log = LoggerFactory.getLogger(PlatformOtpService.class);
  static final Duration TTL = Duration.ofMinutes(10), MIN_GAP = Duration.ofSeconds(60);
  static final int MAX_TRIES = 5;
  private final PlatformUserRepository users; private final PlatformOtpRepository codes; private final PlatformAuthService auth; private final EmailSender mail; private final Clock clock;
  private final byte[] key; private final SecureRandom rnd = new SecureRandom();
  PlatformOtpService(PlatformUserRepository users, PlatformOtpRepository codes, PlatformAuthService auth, EmailSender mail, Clock clock, @Value("${galla.jwt.platform-secret}") String secret) {
    this.users = users; this.codes = codes; this.auth = auth; this.mail = mail; this.clock = clock; this.key = secret.getBytes(StandardCharsets.UTF_8);
  }

  /** Always returns normally, so the caller cannot tell a known address from an unknown one. */
  public void request(String email) {
    var found = users.findByEmail(email.trim());
    if (found.isEmpty() || !"ACTIVE".equals(found.get().status())) return;
    var u = found.get(); var now = clock.instant();
    var last = codes.lastCreatedAt(u.id());
    if (last.isPresent() && last.get().plus(MIN_GAP).isAfter(now)) return;
    codes.deleteOlderThan(u.id(), now.minus(Duration.ofDays(1)));
    String code = String.format("%06d", rnd.nextInt(1_000_000));
    codes.replace(u.id(), hash(u.id().toString(), code), now.plus(TTL));
    try {
      mail.send(u.email(), "Your Galla sign-in code",
          "Hello " + u.name().replaceAll("[\\r\\n]+", " ") + ",\n\nYour Galla sign-in code is " + code + "\nIt works once and expires in 10 minutes.\n\nIf you did not ask for it, ignore this email: nobody can sign in without the code.\n\n— Galla");
    } catch (RuntimeException e) { log.error("Could not send the sign-in code email to {}: {}", u.email(), e.getMessage()); }
  }

  public PlatformAuthService.Login verify(String email, String code) {
    var u = users.findByEmail(email.trim()).orElseThrow(PlatformOtpService::wrong);
    if (u.lockedUntil() != null && u.lockedUntil().isAfter(clock.instant())) throw new ApiException(HttpStatus.LOCKED, "ACCOUNT_LOCKED", "Too many attempts. Try again in a few minutes.");
    if (!"ACTIVE".equals(u.status())) throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "This account is not active.");
    var active = codes.active(u.id(), clock.instant()).orElseThrow(PlatformOtpService::wrong);
    if (active.attempts() >= MAX_TRIES) throw wrong();
    boolean ok = MessageDigest.isEqual(active.hash().getBytes(StandardCharsets.UTF_8), hash(u.id().toString(), code.trim()).getBytes(StandardCharsets.UTF_8));
    if (!ok) { codes.addFailure(active.id()); throw wrong(); }
    if (!codes.consume(active.id())) throw wrong();
    return auth.afterFirstFactor(u);
  }

  private String hash(String userId, String code) {
    try { var m = Mac.getInstance("HmacSHA256"); m.init(new SecretKeySpec(key, "HmacSHA256")); return java.util.HexFormat.of().formatHex(m.doFinal((userId + ":" + code).getBytes(StandardCharsets.UTF_8))); }
    catch (java.security.GeneralSecurityException e) { throw new IllegalStateException(e); }
  }
  private static ApiException wrong() { return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CODE", "That code is not correct or has expired. Ask for a new one."); }
}
