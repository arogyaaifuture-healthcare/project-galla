package app.galla.platform;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
/**
 * Makes sure the super admin exists.
 * GALLA_SUPER_ADMIN_EMAIL (recommended): creates that super admin with no usable password; they sign in with a code emailed to that address. Safe on every start.
 * GALLA_BOOTSTRAP_ADMIN_EMAIL + _PASSWORD (legacy, used by automated tests): creates a password super admin only when no platform user exists yet.
 */
@Component
class PlatformBootstrap implements ApplicationRunner {
  private static final java.security.SecureRandom RNG = new java.security.SecureRandom();
  private static final Logger log = LoggerFactory.getLogger(PlatformBootstrap.class);
  private final PlatformUserRepository users; private final PasswordEncoder encoder; private final String email, password, superAdminEmail;
  PlatformBootstrap(PlatformUserRepository users, PasswordEncoder encoder, @Value("${galla.bootstrap.admin-email:}") String email, @Value("${galla.bootstrap.admin-password:}") String password,
      @Value("${galla.bootstrap.super-admin-email:}") String superAdminEmail) {
    this.users = users; this.encoder = encoder; this.email = email; this.password = password; this.superAdminEmail = superAdminEmail;
  }
  @Override public void run(ApplicationArguments args) {
    if (!superAdminEmail.isBlank()) {
      String e = superAdminEmail.trim().toLowerCase();
      if (users.findByEmail(e).isEmpty()) {
        // a random password nobody knows: this account can only sign in with the emailed code
        byte[] junk = new byte[32]; RNG.nextBytes(junk);
        users.create(e, "Super Admin", encoder.encode(java.util.HexFormat.of().formatHex(junk)), "SUPER_ADMIN");
        log.info("Created the super admin {} (sign in with an emailed code)", e);
      }
    }
    if (superAdminEmail.isBlank() && email.isBlank() && !users.anyExist()) log.warn("No platform user exists and GALLA_SUPER_ADMIN_EMAIL is not set: nobody can sign in to the platform console");
    if (email.isBlank() || password.isBlank() || users.anyExist()) return;
    if (password.length() < 12) throw new IllegalStateException("GALLA_BOOTSTRAP_ADMIN_PASSWORD must be at least 12 characters");
    users.create(email.trim().toLowerCase(), "Super Admin", encoder.encode(password), "SUPER_ADMIN");
    log.info("Created the first super admin {}", email);
  }
}
