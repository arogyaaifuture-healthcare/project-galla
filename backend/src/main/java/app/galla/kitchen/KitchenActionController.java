package app.galla.kitchen;
import app.galla.kitchen.KitchenDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** The people who cook move items through NEW, PREPARING, READY and SERVED (plan 25.13). The cashier and captain only look. */
@RestController @RequestMapping("/api/v1") @PreAuthorize("hasAnyRole('OWNER','MANAGER','KITCHEN')")
public class KitchenActionController {
  private final KitchenService kitchen;
  public KitchenActionController(KitchenService kitchen) { this.kitchen = kitchen; }
  @RequiresActiveSubscription @PostMapping("/order-items/{id}/kitchen-status")
  Moved status(@PathVariable UUID id, @Valid @RequestBody StatusChange c) { var u = CurrentUser.get(); return kitchen.setStatus(u.tenantId(), u.userId(), id, c.to()); }
  @RequiresActiveSubscription @PostMapping("/kots/{id}/bump")
  Moved bump(@PathVariable UUID id) { var u = CurrentUser.get(); return kitchen.bump(u.tenantId(), u.userId(), id); }
}
