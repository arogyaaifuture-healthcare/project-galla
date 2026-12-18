package app.galla.centralmenu;
import app.galla.centralmenu.CentralMenuDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Thin adapter for S25 (central menu). Owner only. */
@RestController @RequestMapping("/api/v1/central-menu") @PreAuthorize("hasRole('OWNER')")
public class CentralMenuController {
  private final CentralMenuService svc;
  public CentralMenuController(CentralMenuService svc) { this.svc = svc; }
  private static UUID tenant() { return CurrentUser.get().tenantId(); }

  @GetMapping("/runs") List<CentralRunView> runs() { return svc.runs(tenant()); }
  @GetMapping("/overrides") List<CentralOverrideView> overrides(@RequestParam UUID outletId) { return svc.overrides(tenant(), outletId); }
  @app.galla.subscription.AllowedWhenInactive @PostMapping("/preview") CentralPublishResult preview(@Valid @RequestBody CentralPublishIn in) { return svc.preview(tenant(), in); }
  @RequiresActiveSubscription @PostMapping("/publish")
  CentralPublishResult publish(@Valid @RequestBody CentralPublishIn in) { var c = CurrentUser.get(); return svc.publish(c.tenantId(), c.userId(), in); }
  @RequiresActiveSubscription @PostMapping("/items/{id}/reset")
  CentralCounts reset(@PathVariable UUID id) { var c = CurrentUser.get(); return svc.reset(c.tenantId(), c.userId(), id); }
}
