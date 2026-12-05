package app.galla.starter;
import app.galla.security.CurrentUser;
import app.galla.starter.StarterDtos.*;
import app.galla.subscription.RequiresActiveSubscription;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Ready-made menus (dhaba / restaurant, pizza shop) an owner or manager can copy into the outlet and then edit like any other item. */
@RestController @RequestMapping("/api/v1/starter-menus") @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
public class StarterController {
  private final StarterService svc;
  public StarterController(StarterService svc) { this.svc = svc; }

  @GetMapping List<TemplateView> list() { return svc.templates(); }
  @RequiresActiveSubscription @PostMapping("/{key}/apply")
  ApplyResult apply(@PathVariable String key, @RequestParam UUID outletId) { var c = CurrentUser.get(); return svc.apply(c.tenantId(), c.userId(), outletId, key); }
}
