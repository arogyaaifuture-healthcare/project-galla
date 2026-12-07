package app.galla.pricing;
import app.galla.pricing.PricingDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** S19 Price rules (happy hour, lunch menu, delivery-only prices): owner and manager. The order screen reads the rules through /catalog/pos. */
@RestController @RequestMapping("/api/v1/price-rules")
public class PriceRuleController {
  private final PriceRuleService svc;
  public PriceRuleController(PriceRuleService svc) { this.svc = svc; }

  @GetMapping @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
  List<RuleView> list(@RequestParam UUID outletId) { return svc.rules(CurrentUser.get().tenantId(), outletId); }
  @RequiresActiveSubscription @PostMapping @PreAuthorize("hasAnyRole('OWNER','MANAGER')") @ResponseStatus(HttpStatus.CREATED)
  RuleView create(@RequestParam UUID outletId, @Valid @RequestBody RuleBody in) { var c = CurrentUser.get(); return svc.create(c.tenantId(), c.userId(), outletId, in); }
  @RequiresActiveSubscription @PutMapping("/{id}") @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
  RuleView replace(@PathVariable UUID id, @Valid @RequestBody RuleBody in) { var c = CurrentUser.get(); return svc.replace(c.tenantId(), c.userId(), id, in); }
  @RequiresActiveSubscription @DeleteMapping("/{id}") @PreAuthorize("hasAnyRole('OWNER','MANAGER')") @ResponseStatus(HttpStatus.NO_CONTENT)
  void delete(@PathVariable UUID id) { var c = CurrentUser.get(); svc.delete(c.tenantId(), c.userId(), id); }
}
