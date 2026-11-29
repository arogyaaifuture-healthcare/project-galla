package app.galla.platform;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The super admin manages the people who work at Galla itself (support staff, more super admins). */
@Service
public class PlatformStaffService {
  private final PlatformUserRepository users; private final PasswordEncoder encoder; private final AuditLog audit;
  PlatformStaffService(PlatformUserRepository users, PasswordEncoder encoder, AuditLog audit) { this.users = users; this.encoder = encoder; this.audit = audit; }

  public List<PlatformUserRepository.PUser> list() { return users.list(); }

  @Transactional public UUID create(UUID adminId, String email, String name, String role, String password) {
    String e = email.trim().toLowerCase();
    if (users.findByEmail(e).isPresent()) throw ApiException.conflict("EMAIL_TAKEN", "A platform user with this email already exists");
    UUID id = users.create(e, name.trim(), encoder.encode(password), role);
    audit.record(AuditEvent.platformUser(null, adminId, "PLATFORM_USER_CREATED", "platform_user", id, Map.of("role", role, "email", e), null));
    return id;
  }

  @Transactional public void setActive(UUID adminId, UUID id, boolean active) {
    var u = users.findById(id).orElseThrow(() -> ApiException.notFound("User"));
    if (!active) {
      if (id.equals(adminId)) throw ApiException.conflict("CANNOT_DISABLE_SELF", "You cannot disable your own account");
      if ("SUPER_ADMIN".equals(u.role()) && "ACTIVE".equals(u.status()) && users.countActiveSuperAdmins() <= 1) throw ApiException.conflict("LAST_SUPER_ADMIN", "At least one active super admin must remain");
    }
    users.setStatus(id, active ? "ACTIVE" : "DISABLED");
    audit.record(AuditEvent.platformUser(null, adminId, active ? "PLATFORM_USER_ENABLED" : "PLATFORM_USER_DISABLED", "platform_user", id, Map.of(), null));
  }
}
