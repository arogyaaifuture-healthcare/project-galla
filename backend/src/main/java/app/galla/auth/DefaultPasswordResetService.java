package app.galla.auth;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.notify.EmailSender;
import app.galla.notify.EmailTemplates;
import app.galla.user.UserRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** A code lives 15 minutes, allows 5 wrong tries, works once, and a new one can be asked for once a minute. */
@Service
class DefaultPasswordResetService implements PasswordResetService {
  private static final Logger log = LoggerFactory.getLogger(DefaultPasswordResetService.class);
  static final Duration TTL = Duration.ofMinutes(15), MIN_GAP = Duration.ofSeconds(60);
  static final int MAX_TRIES = 5;
  private final UserRepository users; private final PasswordResetRepository codes; private final RefreshTokens sessions; private final PasswordEncoder encoder;
  private final EmailSender mail; private final AuditLog audit; private final Clock clock; private final byte[] key; private final SecureRandom rnd = new SecureRandom();

  DefaultPasswordResetService(UserRepository users, PasswordResetRepository codes, RefreshTokens sessions, PasswordEncoder encoder, EmailSender mail, AuditLog audit, Clock clock, @Value("${galla.jwt.secret}") String secret) {
    this.users = users; this.codes = codes; this.sessions = sessions; this.encoder = encoder; this.mail = mail; this.audit = audit; this.clock = clock; this.key = secret.getBytes(StandardCharsets.UTF_8);
  }

  private static boolean usable(UserRepository.Account u) { return "ACTIVE".equals(u.status()) && "ACTIVE".equals(u.tenantStatus()); }

  @Override @Transactional
  public void request(String email) {
    var found = users.findByEmail(email.trim());
    if (found.isEmpty() || !usable(found.get())) return;
    var u = found.get(); var now = clock.instant();
    var last = codes.lastCreatedAt(u.id());
    if (last.isPresent() && last.get().plus(MIN_GAP).isAfter(now)) return;
    codes.deleteOlderThan(u.id(), now.minus(Duration.ofDays(1)));
    String code = String.format("%06d", rnd.nextInt(1_000_000));
    codes.replace(u.id(), hash(u.id().toString(), code), now.plus(TTL));
    audit.record(AuditEvent.tenantUser(u.tenantId(), u.id(), "PASSWORD_RESET_REQUESTED", "user", u.id(), Map.of()));
    try {
      var m = EmailTemplates.passwordResetCode(u.name(), code, (int) TTL.toMinutes());
      mail.sendRich(u.email(), m.subject(), m.body(), m.html());
    } catch (RuntimeException e) { log.error("Could not send the password reset email to {}: {}", u.email(), e.getMessage()); }
  }

  /** Not transactional as a whole: a wrong-try count must be saved even though the request is rejected. */
  @Override
  public void confirm(String email, String code, String newPassword) {
    var u = users.findByEmail(email.trim()).filter(DefaultPasswordResetService::usable).orElseThrow(DefaultPasswordResetService::wrong);
    var active = codes.active(u.id(), clock.instant()).orElseThrow(DefaultPasswordResetService::wrong);
    if (active.attempts() >= MAX_TRIES) throw wrong();
    boolean ok = MessageDigest.isEqual(active.hash().getBytes(StandardCharsets.UTF_8), hash(u.id().toString(), code.trim()).getBytes(StandardCharsets.UTF_8));
    if (!ok) { codes.addFailure(active.id()); throw wrong(); }
    // a right code with an unusable new password is refused without using the code up, so the person can try another password
    if (encoder.matches(newPassword, u.passwordHash())) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PASSWORD_UNCHANGED", "Choose a password you have not used just now");
    if (!codes.consume(active.id())) throw wrong();
    users.setPassword(u.tenantId(), u.id(), encoder.encode(newPassword));
    sessions.endAllSessions(u.id());
    audit.record(AuditEvent.tenantUser(u.tenantId(), u.id(), "PASSWORD_RESET", "user", u.id(), Map.of()));
  }

  private String hash(String userId, String code) {
    try { var m = Mac.getInstance("HmacSHA256"); m.init(new SecretKeySpec(key, "HmacSHA256")); return java.util.HexFormat.of().formatHex(m.doFinal((userId + ":" + code).getBytes(StandardCharsets.UTF_8))); }
    catch (java.security.GeneralSecurityException e) { throw new IllegalStateException(e); }
  }
  private static ApiException wrong() { return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CODE", "That code is not correct or has expired. Ask for a new one."); }
}
