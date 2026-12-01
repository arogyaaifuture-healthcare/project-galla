package app.galla.platform;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Port for the platform's view of a restaurant: creating one and reading its details. */
public interface TenantAdminRepository {
  record Info(UUID id, String name, String status, String contactName, String contactEmail, String contactPhone, Instant createdAt, String deactivatedReason) {}
  record OutletInfo(UUID id, String name, String timezone, String status) {}
  UUID createTenant(String name, String contactName, String contactEmail, String contactPhone, UUID createdBy);
  UUID createOutlet(UUID tenantId, String name, String timezone);
  /** The first OWNER, who must change the password at first sign-in. */
  UUID createOwner(UUID tenantId, String name, String email, String phone, String passwordHash);
  Optional<Info> find(UUID tenantId);
  /** Records the super admin's decision on a registration: sets the status (ACTIVE or REJECTED) and when and why. */
  boolean decide(UUID tenantId, String status, String note);
  List<OutletInfo> outlets(UUID tenantId);
  Map<String, Integer> activeUsersByRole(UUID tenantId);
}
