package app.galla.platform;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Proof that the password step succeeded, valid for 5 minutes and good for nothing except the 2FA step. Signed (HMAC) with a key derived from the platform secret, so it can never be mistaken for an access token. */
@Component
class TwoFactorChallenge {
  private static final long TTL_SECONDS = 300;
  private final SecretKeySpec key; private final Clock clock;
  TwoFactorChallenge(@Value("${galla.jwt.platform-secret}") String secret, Clock clock) { this.key = new SecretKeySpec(("2fa-challenge:" + secret).getBytes(StandardCharsets.UTF_8), "HmacSHA256"); this.clock = clock; }
  private String sign(String body) {
    try { Mac m = Mac.getInstance("HmacSHA256"); m.init(key); return Base64.getUrlEncoder().withoutPadding().encodeToString(m.doFinal(body.getBytes(StandardCharsets.UTF_8))); }
    catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
  }
  String issue(UUID userId) { String body = userId + "." + (clock.instant().getEpochSecond() + TTL_SECONDS); return body + "." + sign(body); }
  Optional<UUID> verify(String token) {
    try {
      int i = token.lastIndexOf('.'); if (i < 0) return Optional.empty();
      String body = token.substring(0, i);
      if (!MessageDigest.isEqual(sign(body).getBytes(StandardCharsets.UTF_8), token.substring(i + 1).getBytes(StandardCharsets.UTF_8))) return Optional.empty();
      String[] p = body.split("\\."); if (p.length != 2 || Long.parseLong(p[1]) < clock.instant().getEpochSecond()) return Optional.empty();
      return Optional.of(UUID.fromString(p[0]));
    } catch (RuntimeException e) { return Optional.empty(); }
  }
}
