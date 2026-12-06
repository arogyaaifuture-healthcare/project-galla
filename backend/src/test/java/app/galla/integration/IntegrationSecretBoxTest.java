package app.galla.integration;
import static org.junit.jupiter.api.Assertions.*;
import app.galla.common.ApiException;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class IntegrationSecretBoxTest {
  private static String key(int n) { return Base64.getEncoder().encodeToString(new byte[n]); }

  @Test void encryptsAndDecryptsAndNeverRepeatsTheSameCiphertext() {
    var box = new IntegrationSecretBox(key(32));
    assertTrue(box.available());
    var a = box.encrypt("client-secret-123"); var b = box.encrypt("client-secret-123");
    assertNotEquals(a, b); assertFalse(a.contains("client-secret-123"));
    assertEquals("client-secret-123", box.decrypt(a)); assertEquals("client-secret-123", box.decrypt(b));
  }
  @Test void withoutAKeyItIsUnavailableAndRefusesToWork() {
    var box = new IntegrationSecretBox("");
    assertFalse(box.available());
    var e = assertThrows(ApiException.class, () -> box.encrypt("x"));
    assertEquals("INTEGRATIONS_UNAVAILABLE", e.code());
    assertThrows(ApiException.class, () -> box.decrypt("AAAA"));
  }
  @Test void aWrongSizedKeyIsRejectedAtStartup() { assertThrows(IllegalStateException.class, () -> new IntegrationSecretBox(key(16))); }
  @Test void anotherKeyCannotReadTheData() {
    var one = new IntegrationSecretBox(key(32)); var other = new IntegrationSecretBox(Base64.getEncoder().encodeToString("abcdefghijklmnopqrstuvwxyz012345".getBytes()));
    assertThrows(IllegalStateException.class, () -> other.decrypt(one.encrypt("secret")));
  }
}
