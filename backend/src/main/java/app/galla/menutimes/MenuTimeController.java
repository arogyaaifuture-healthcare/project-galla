package app.galla.menutimes;
import app.galla.menutimes.MenuTimeDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Menu times (breakfast, lunch, dinner): owner and manager. The order screen reads the result through /catalog/pos. */
@RestController @RequestMapping("/api/v1/menu-times")
public class MenuTimeController {
  private final MenuTimeService svc;
  public MenuTimeController(MenuTimeService svc) { this.svc = svc; }

  @GetMapping @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
  List<MenuTimeView> list(@RequestParam UUID outletId) { return svc.windows(CurrentUser.get().tenantId(), outletId); }
  @RequiresActiveSubscription @PostMapping @PreAuthorize("hasAnyRole('OWNER','MANAGER')") @ResponseStatus(HttpStatus.CREATED)
  MenuTimeView create(@RequestParam UUID outletId, @Valid @RequestBody MenuTimeBody in) { var c = CurrentUser.get(); return svc.create(c.tenantId(), c.userId(), outletId, in); }
  @RequiresActiveSubscription @PutMapping("/{id}") @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
  MenuTimeView replace(@PathVariable UUID id, @Valid @RequestBody MenuTimeBody in) { var c = CurrentUser.get(); return svc.replace(c.tenantId(), c.userId(), id, in); }
  @RequiresActiveSubscription @DeleteMapping("/{id}") @PreAuthorize("hasAnyRole('OWNER','MANAGER')") @ResponseStatus(HttpStatus.NO_CONTENT)
  void delete(@PathVariable UUID id) { var c = CurrentUser.get(); svc.delete(c.tenantId(), c.userId(), id); }
}
