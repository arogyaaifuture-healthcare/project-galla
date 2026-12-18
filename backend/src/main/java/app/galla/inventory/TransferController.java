package app.galla.inventory;

import app.galla.inventory.StockOpsDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Stock transfers between outlets. Owners, managers and stock-keepers. */
@RestController @RequestMapping("/api/v1/inventory/transfers")
class TransferController {
  private static final String READ = "hasAnyRole('OWNER','MANAGER','INVENTORY','ACCOUNTANT')", WRITE = "hasAnyRole('OWNER','MANAGER','INVENTORY')";
  private final TransferService svc;
  TransferController(TransferService svc) { this.svc = svc; }
  private static UUID t() { return CurrentUser.get().tenantId(); }
  private static UUID u() { return CurrentUser.get().userId(); }

  @PreAuthorize(READ) @GetMapping List<XferRow> list(@RequestParam UUID outletId) { return svc.list(t(), outletId); }
  @PreAuthorize(READ) @GetMapping("/{id}") XferView get(@PathVariable UUID id) { return svc.get(t(), id); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PostMapping @ResponseStatus(HttpStatus.CREATED) XferView create(@Valid @RequestBody XferIn in) { return svc.create(t(), u(), in); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PostMapping("/{id}/send") XferView send(@PathVariable UUID id) { return svc.send(t(), u(), id); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PostMapping("/{id}/receive") XferView receive(@PathVariable UUID id, @RequestBody(required = false) @Valid XferReceiveIn in) { return svc.receive(t(), u(), id, in); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PostMapping("/{id}/cancel") XferView cancel(@PathVariable UUID id) { return svc.cancel(t(), u(), id); }
}
