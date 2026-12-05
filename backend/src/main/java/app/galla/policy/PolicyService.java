package app.galla.policy;
import app.galla.policy.PolicyDtos.*;
import java.util.List;
import java.util.UUID;

public interface PolicyService {
  /** Active and inactive codes of one kind; the first read of a kind creates the editable default list. */
  List<ReasonCodeView> reasonCodes(UUID tenant, String kind);
  ReasonCodeView createReasonCode(UUID tenant, UUID user, ReasonCodeIn in);
  ReasonCodeView updateReasonCode(UUID tenant, UUID user, UUID id, ReasonCodePatch patch);
  /** True when this code exists, is active and is of the given kind. Used by NC bills, refunds, cash movements and credit adjustments. */
  boolean isActiveReason(UUID tenant, String kind, String code);

  List<PermissionView> permissions(UUID tenant, UUID outlet);
  List<PermissionView> savePermissions(UUID tenant, UUID user, UUID outlet, PermissionsIn in);
  /** The answer for one role: the outlet's own setting, else the built-in default (OPEN_ITEM: owner and manager). */
  boolean allowed(UUID tenant, UUID outlet, String role, String permission);
}
