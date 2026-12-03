package app.galla.platform;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.net.URLEncoder;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** RFC 6238 time-based one-time passwords (HMAC-SHA1, 30 second steps, 6 digits): what Google Authenticator, Authy and 1Password expect. */
public final class Totp {
  private Totp() {}
  public static final int STEP_SECONDS = 30;
  private static final String B32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

  private static final SecureRandom RNG = new SecureRandom();

  public static String newSecret() { byte[] b = new byte[20]; RNG.nextBytes(b); return base32(b); }

  static String base32(byte[] data) {
    StringBuilder sb = new StringBuilder(); int buffer = 0, bits = 0;
    for (byte x : data) {
      buffer = (buffer << 8) | (x & 0xff); bits += 8;
      while (bits >= 5) { sb.append(B32.charAt((buffer >>> (bits - 5)) & 31)); bits -= 5; }
      buffer &= (1 << bits) - 1;
    }
    if (bits > 0) sb.append(B32.charAt((buffer << (5 - bits)) & 31));
    return sb.toString();
  }
  static byte[] unbase32(String s) {
    var out = new ByteArrayOutputStream(); int buffer = 0, bits = 0;
    for (char c : s.toUpperCase().replace("=", "").toCharArray()) {
      int v = B32.indexOf(c); if (v < 0) throw new IllegalArgumentException("Not a base32 secret");
      buffer = (buffer << 5) | v; bits += 5;
      if (bits >= 8) { out.write((buffer >>> (bits - 8)) & 0xff); bits -= 8; }
      buffer &= (1 << bits) - 1;
    }
    return out.toByteArray();
  }

  public static String code(String secret, long step) {
    try {
      Mac mac = Mac.getInstance("HmacSHA1"); mac.init(new SecretKeySpec(unbase32(secret), "HmacSHA1"));
      byte[] h = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array());
      int o = h[h.length - 1] & 0xf;
      int bin = ((h[o] & 0x7f) << 24) | ((h[o + 1] & 0xff) << 16) | ((h[o + 2] & 0xff) << 8) | (h[o + 3] & 0xff);
      return String.format("%06d", bin % 1_000_000);
    } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
  }
  public static long stepAt(long epochSeconds) { return epochSeconds / STEP_SECONDS; }

  /** Accepts the current step and one either side (clock drift). Returns the matched step, or -1. A step at or before {@code lastUsedStep} is refused, so a code works only once. */
  public static long verify(String secret, String code, long nowStep, long lastUsedStep) {
    if (code == null || !code.matches("^\\d{6}$")) return -1;
    for (long d = -1; d <= 1; d++) {
      long step = nowStep + d;
      if (step > lastUsedStep && MessageDigest.isEqual(code(secret, step).getBytes(StandardCharsets.UTF_8), code.getBytes(StandardCharsets.UTF_8))) return step;
    }
    return -1;
  }
  public static String uri(String issuer, String account, String secret) {
    String i = URLEncoder.encode(issuer, StandardCharsets.UTF_8).replace("+", "%20"), a = URLEncoder.encode(account, StandardCharsets.UTF_8).replace("+", "%20");
    return "otpauth://totp/" + i + ":" + a + "?secret=" + secret + "&issuer=" + i + "&algorithm=SHA1&digits=6&period=" + STEP_SECONDS;
  }
}
