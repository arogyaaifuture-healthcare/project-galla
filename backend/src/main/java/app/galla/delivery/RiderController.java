package app.galla.delivery;

import app.galla.delivery.DeliveryDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** What a rider sees and does from their phone: their own deliveries, moving them along, and sharing where they are. */
@RestController @RequestMapping("/api/v1/rider") @PreAuthorize("hasRole('RIDER')")
class RiderController {
  private final DeliveryService svc;
  RiderController(DeliveryService svc) { this.svc = svc; }
  private static UUID t() { return CurrentUser.get().tenantId(); }
  private static UUID u() { return CurrentUser.get().userId(); }

  @GetMapping("/deliveries") List<RiderJobView> jobs() { return svc.jobs(t(), u()); }
  @GetMapping("/summary") RiderSummary summary() { return svc.riderSummary(t(), u()); }
  @GetMapping("/offers") List<RiderOfferView> offers() { return svc.riderOffers(t(), u()); }
  @RequiresActiveSubscription @PostMapping("/offers/{id}/accept") DeliveryView accept(@PathVariable UUID id) { return svc.acceptOffer(t(), u(), id); }
  @RequiresActiveSubscription @PostMapping("/offers/{id}/decline") OfferAnswerOut decline(@PathVariable UUID id) { return svc.declineOffer(t(), u(), id); }
  @RequiresActiveSubscription @PostMapping("/deliveries/{id}/status") DeliveryView status(@PathVariable UUID id, @Valid @RequestBody DeliveryStatusIn in) { return svc.riderStatus(t(), u(), id, in.to(), in.note()); }
  @RequiresActiveSubscription @PostMapping("/location") RiderLocationOut location(@Valid @RequestBody RiderLocationIn in) { return svc.location(t(), u(), in); }
}
