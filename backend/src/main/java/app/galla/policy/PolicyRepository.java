package app.galla.policy;
import app.galla.policy.PolicyDtos.*;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Port for reason codes and per-outlet role permissions. */
public interface PolicyRepository {
  boolean outletBelongsToTenant(UUID tenant, UUID outlet);
  int countReasonCodes(UUID tenant, String kind);
  void insertReasonCode(UUID tenant, String kind, String code, String label);
  List<ReasonCodeView> reasonCodes(UUID tenant, String kind);
  Optional<ReasonCodeView> reasonCode(UUID tenant, UUID id);
  void updateReasonCode(UUID tenant, UUID id, String label, Boolean active);
  /** Stored rows only; a role with no row uses the built-in default. */
  List<PermissionView> storedPermissions(UUID tenant, UUID outlet);
  void savePermission(UUID tenant, UUID outlet, String role, String permission, boolean allowed);
}
