package app.galla.integration;
import app.galla.integration.IntegrationDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Online-order integration accounts: owners and managers can see them, only the owner connects, changes or disables one. */
@RestController @RequestMapping("/api/v1/integrations")
public class IntegrationController {
  private final IntegrationService svc;
  public IntegrationController(IntegrationService svc) { this.svc = svc; }

  @GetMapping("/accounts") @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
  List<AccountView> accounts(@RequestParam(required = false) UUID outletId) { return svc.accounts(CurrentUser.get().tenantId(), outletId); }
  @RequiresActiveSubscription @PostMapping("/accounts") @PreAuthorize("hasRole('OWNER')") @ResponseStatus(HttpStatus.CREATED)
  AccountView create(@Valid @RequestBody AccountIn in) { var c = CurrentUser.get(); return svc.create(c.tenantId(), c.userId(), in); }
  @RequiresActiveSubscription @PatchMapping("/accounts/{id}") @PreAuthorize("hasRole('OWNER')")
  AccountView update(@PathVariable UUID id, @Valid @RequestBody AccountPatch p) { var c = CurrentUser.get(); return svc.update(c.tenantId(), c.userId(), id, p); }
}
