package app.galla.payment;
import app.galla.payment.PaymentAccountDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Settings → Payment accounts. Everyone who takes payments can list the accounts; only the owner changes them. */
@RestController @RequestMapping("/api/v1/payment-accounts")
public class PaymentAccountController {
  private final PaymentAccountService accounts;
  public PaymentAccountController(PaymentAccountService accounts) { this.accounts = accounts; }

  @GetMapping @PreAuthorize("hasAnyRole('OWNER','MANAGER','CASHIER')")
  List<View> list(@RequestParam UUID outletId) { var c = CurrentUser.get(); return accounts.list(c.tenantId(), c.role(), outletId); }
  @RequiresActiveSubscription @PostMapping @PreAuthorize("hasRole('OWNER')") @ResponseStatus(HttpStatus.CREATED)
  View add(@Valid @RequestBody In in) { var c = CurrentUser.get(); return accounts.add(c.tenantId(), c.userId(), in); }
  @RequiresActiveSubscription @PutMapping("/{id}") @PreAuthorize("hasRole('OWNER')")
  View update(@PathVariable UUID id, @Valid @RequestBody Patch p) { var c = CurrentUser.get(); return accounts.update(c.tenantId(), c.userId(), id, p); }
  @RequiresActiveSubscription @DeleteMapping("/{id}") @PreAuthorize("hasRole('OWNER')")
  View deactivate(@PathVariable UUID id) { var c = CurrentUser.get(); return accounts.deactivate(c.tenantId(), c.userId(), id); }
  @RequiresActiveSubscription @PostMapping("/{id}/default") @PreAuthorize("hasRole('OWNER')")
  View makeDefault(@PathVariable UUID id) { var c = CurrentUser.get(); return accounts.makeDefault(c.tenantId(), c.userId(), id); }
}
