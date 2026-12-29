package app.galla.inventory;

import app.galla.inventory.ExpiryDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Expiry dates on stock batches: what to use or throw first. */
@RestController @RequestMapping("/api/v1/inventory/expiry")
class ExpiryController {
  private static final String READ = "hasAnyRole('OWNER','MANAGER','INVENTORY','ACCOUNTANT')", WRITE = "hasAnyRole('OWNER','MANAGER','INVENTORY')";
  private final ExpiryService svc;
  ExpiryController(ExpiryService svc) { this.svc = svc; }

  @PreAuthorize(READ) @GetMapping ExpiryView list(@RequestParam UUID outletId) { return svc.list(CurrentUser.get().tenantId(), outletId); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PostMapping Lot add(@Valid @RequestBody LotIn in) { return svc.add(CurrentUser.get().tenantId(), CurrentUser.get().userId(), in); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PostMapping("/{id}/close")
  void close(@PathVariable UUID id, @Valid @RequestBody CloseIn in) { svc.close(CurrentUser.get().tenantId(), CurrentUser.get().userId(), id, in.outcome()); }
}
