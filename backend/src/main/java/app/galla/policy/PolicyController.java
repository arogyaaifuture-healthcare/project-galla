package app.galla.policy;
import app.galla.policy.PolicyDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Reason codes (read: any signed-in staff, write: owner or manager) and per-outlet role permissions (owner). */
@RestController @RequestMapping("/api/v1")
public class PolicyController {
  private final PolicyService svc;
  public PolicyController(PolicyService svc) { this.svc = svc; }

  @GetMapping("/reason-codes") List<ReasonCodeView> reasonCodes(@RequestParam(required = false) String kind) { return svc.reasonCodes(CurrentUser.get().tenantId(), kind); }
  @RequiresActiveSubscription @PostMapping("/reason-codes") @PreAuthorize("hasAnyRole('OWNER','MANAGER')") @ResponseStatus(HttpStatus.CREATED)
  ReasonCodeView create(@Valid @RequestBody ReasonCodeIn in) { var c = CurrentUser.get(); return svc.createReasonCode(c.tenantId(), c.userId(), in); }
  @RequiresActiveSubscription @PutMapping("/reason-codes/{id}") @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
  ReasonCodeView update(@PathVariable UUID id, @Valid @RequestBody ReasonCodePatch p) { var c = CurrentUser.get(); return svc.updateReasonCode(c.tenantId(), c.userId(), id, p); }

  @GetMapping("/outlets/{outletId}/role-permissions") @PreAuthorize("hasRole('OWNER')")
  List<PermissionView> permissions(@PathVariable UUID outletId) { return svc.permissions(CurrentUser.get().tenantId(), outletId); }
  @RequiresActiveSubscription @PutMapping("/outlets/{outletId}/role-permissions") @PreAuthorize("hasRole('OWNER')")
  List<PermissionView> savePermissions(@PathVariable UUID outletId, @Valid @RequestBody PermissionsIn in) { var c = CurrentUser.get(); return svc.savePermissions(c.tenantId(), c.userId(), outletId, in); }
}
