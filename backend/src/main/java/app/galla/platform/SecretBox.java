package app.galla.platform;
import app.galla.common.ApiException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Encrypts small secrets (the 2FA seed) before they are stored. AES-256-GCM; the key comes from GALLA_TOTP_KEY (base64, 32 bytes) and never from the database. */
@Component
public class SecretBox {
  private final SecretKeySpec key; private final SecureRandom random = new SecureRandom();
  SecretBox(@Value("${galla.totp.key:}") String base64Key) {
    SecretKeySpec k = null;
    if (base64Key != null && !base64Key.isBlank()) {
      byte[] raw = Base64.getDecoder().decode(base64Key.trim());
      if (raw.length != 32) throw new IllegalStateException("GALLA_TOTP_KEY must be 32 bytes, base64 encoded");
      k = new SecretKeySpec(raw, "AES");
    }
    this.key = k;
  }
  public boolean available() { return key != null; }
  private SecretKeySpec need() { if (key == null) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "TWO_FACTOR_UNAVAILABLE", "Two-factor sign-in is not configured on this server."); return key; }
  public String encrypt(String plain) {
    try {
      byte[] iv = new byte[12]; random.nextBytes(iv);
      Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, need(), new GCMParameterSpec(128, iv));
      byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
      return Base64.getEncoder().encodeToString(ByteBuffer.allocate(iv.length + ct.length).put(iv).put(ct).array());
    } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
  }
  public String decrypt(String stored) {
    try {
      byte[] all = Base64.getDecoder().decode(stored);
      Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, need(), new GCMParameterSpec(128, all, 0, 12));
      return new String(c.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
    } catch (GeneralSecurityException e) { throw new IllegalStateException("Stored secret cannot be decrypted (wrong GALLA_TOTP_KEY?)", e); }
  }
}
