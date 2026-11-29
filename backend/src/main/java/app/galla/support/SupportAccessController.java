package app.galla.support;
import app.galla.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
public class SupportAccessController {
  public record GrantRequest(@Min(1) @Max(168) int hours) {}
  private final SupportAccessService service;
  public SupportAccessController(SupportAccessService service) { this.service = service; }

  @GetMapping("/api/v1/support-access") @PreAuthorize("hasRole('OWNER')") List<SupportAccessRepository.Grant> list() { return service.list(CurrentUser.get().tenantId()); }
  @app.galla.subscription.AllowedWhenInactive @PostMapping("/api/v1/support-access") @PreAuthorize("hasRole('OWNER')") @ResponseStatus(HttpStatus.CREATED)
  SupportAccessRepository.Grant grant(@Valid @RequestBody GrantRequest r) { var c = CurrentUser.get(); return service.grant(c.tenantId(), c.userId(), r.hours()); }
  @app.galla.subscription.AllowedWhenInactive @DeleteMapping("/api/v1/support-access/{id}") @PreAuthorize("hasRole('OWNER')") void revoke(@PathVariable UUID id) { var c = CurrentUser.get(); service.revoke(c.tenantId(), c.userId(), id); }

  // platform staff (super admin or support)
  @GetMapping("/api/v1/platform/support/tenants") List<SupportAccessRepository.TenantGrant> allowing() { return service.tenantsAllowingAccess(); }
  @GetMapping("/api/v1/platform/support/tenants/{id}") Map<String, Object> view(@PathVariable UUID id) { return service.view(CurrentUser.Platform.get().userId(), id); }
}
