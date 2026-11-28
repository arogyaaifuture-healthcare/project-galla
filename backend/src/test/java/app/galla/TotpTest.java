package app.galla;
import static org.junit.jupiter.api.Assertions.*;
import app.galla.platform.Totp;
import org.junit.jupiter.api.Test;

class TotpTest {
  static final String RFC_SECRET = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"; // base32 of the RFC 6238 test key "12345678901234567890"
  @Test void matchesTheRfc6238TestVectors() {
    assertEquals("287082", Totp.code(RFC_SECRET, 59 / 30));
    assertEquals("081804", Totp.code(RFC_SECRET, 1111111109L / 30));
    assertEquals("005924", Totp.code(RFC_SECRET, 1234567890L / 30));
  }
  @Test void acceptsOneStepOfClockDriftButNotMore() {
    long now = 1_000_000; String c = Totp.code(RFC_SECRET, now);
    assertEquals(now, Totp.verify(RFC_SECRET, c, now, -1));
    assertEquals(now, Totp.verify(RFC_SECRET, c, now + 1, -1));
    assertEquals(-1, Totp.verify(RFC_SECRET, c, now + 2, -1));
    assertEquals(-1, Totp.verify(RFC_SECRET, c, now - 2, -1));
  }
  @Test void aCodeWorksOnlyOnce() {
    long now = 1_000_000; String c = Totp.code(RFC_SECRET, now);
    long used = Totp.verify(RFC_SECRET, c, now, -1);
    assertEquals(-1, Totp.verify(RFC_SECRET, c, now, used));
  }
  @Test void rejectsMalformedCodes() {
    for (String bad : new String[] {null, "", "12345", "1234567", "abcdef", "12 456"}) assertEquals(-1, Totp.verify(RFC_SECRET, bad, 1, -1), String.valueOf(bad));
  }
  @Test void newSecretsAreRandomAndRoundTrip() {
    String a = Totp.newSecret(), b = Totp.newSecret();
    assertNotEquals(a, b); assertEquals(32, a.length());
    assertEquals(6, Totp.code(a, 5).length());
  }
  @Test void otpauthUriCarriesTheSecretAndIssuer() {
    String u = Totp.uri("Galla", "root@galla.test", RFC_SECRET);
    assertTrue(u.startsWith("otpauth://totp/Galla:root%40galla.test?secret=" + RFC_SECRET + "&issuer=Galla"), u);
  }
}
