package app.galla.delivery;

import app.galla.delivery.DeliveryDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Delivery charges, riders and the delivery board, for restaurant staff. */
@RestController @RequestMapping("/api/v1")
class DeliveryController {
  private static final String BOSS = "hasAnyRole('OWNER','MANAGER')", DESK = "hasAnyRole('OWNER','MANAGER','CASHIER')", TAKERS = "hasAnyRole('OWNER','MANAGER','CASHIER','CAPTAIN')";
  private final DeliveryService svc;
  DeliveryController(DeliveryService svc) { this.svc = svc; }
  private static UUID t() { return CurrentUser.get().tenantId(); }
  private static UUID u() { return CurrentUser.get().userId(); }

  @PreAuthorize(BOSS) @GetMapping("/outlets/{id}/delivery-settings") DeliverySettingsView settings(@PathVariable UUID id) { return svc.settings(t(), id); }
  @RequiresActiveSubscription @PreAuthorize("hasRole('OWNER')") @PutMapping("/outlets/{id}/delivery-settings") DeliverySettingsView save(@PathVariable UUID id, @Valid @RequestBody DeliverySettingsIn in) { return svc.saveSettings(t(), u(), id, in); }
  @PreAuthorize(DESK) @GetMapping("/outlets/{id}/delivery-slabs") List<DeliverySlabView> slabs(@PathVariable UUID id) { return svc.slabs(t(), id); }
  @RequiresActiveSubscription @PreAuthorize("hasRole('OWNER')") @PutMapping("/outlets/{id}/delivery-slabs") List<DeliverySlabView> saveSlabs(@PathVariable UUID id, @Valid @RequestBody DeliverySlabsIn in) { return svc.saveSlabs(t(), u(), id, in); }
  @RequiresActiveSubscription @PreAuthorize(TAKERS) @PostMapping("/delivery-charge/quote") DeliveryQuoteOut quote(@Valid @RequestBody DeliveryQuoteIn in) { return svc.quote(t(), in); }

  @PreAuthorize(TAKERS) @GetMapping("/riders") List<RiderView> riders(@RequestParam UUID outletId) { return svc.riders(t(), outletId); }
  @RequiresActiveSubscription @PreAuthorize(BOSS) @PostMapping("/riders") RiderView createRider(@Valid @RequestBody RiderIn in) { return svc.createRider(t(), u(), in); }
  @RequiresActiveSubscription @PreAuthorize(BOSS) @PutMapping("/riders/{id}") RiderView updateRider(@PathVariable UUID id, @Valid @RequestBody RiderIn in) { return svc.updateRider(t(), u(), id, in); }

  @PreAuthorize(TAKERS) @GetMapping("/orders/{id}/delivery") DeliveryView forOrder(@PathVariable UUID id) { return svc.forOrder(t(), id); }
  @RequiresActiveSubscription @PreAuthorize(TAKERS) @PutMapping("/orders/{id}/delivery") DeliveryView saveForOrder(@PathVariable UUID id, @Valid @RequestBody DeliveryIn in) { return svc.saveForOrder(t(), u(), id, in); }
  @PreAuthorize(TAKERS) @GetMapping("/deliveries") List<DeliveryView> list(@RequestParam UUID outletId, @RequestParam(defaultValue = "active") String scope) { return svc.list(t(), outletId, !"recent".equals(scope)); }
  @PreAuthorize(TAKERS) @GetMapping("/deliveries/{id}/rider-location") RiderPlace riderPlace(@PathVariable UUID id) { return svc.riderPlace(t(), id); }
  @PreAuthorize(TAKERS) @GetMapping("/deliveries/{id}") DeliveryView get(@PathVariable UUID id) { return svc.get(t(), id); }
  @RequiresActiveSubscription @PreAuthorize(DESK) @PostMapping("/deliveries/{id}/assign") DeliveryView assign(@PathVariable UUID id, @Valid @RequestBody DeliveryAssignIn in) { return svc.assign(t(), u(), id, in.riderId()); }
  @RequiresActiveSubscription @PreAuthorize(DESK) @PostMapping("/deliveries/{id}/status") DeliveryView status(@PathVariable UUID id, @Valid @RequestBody DeliveryStatusIn in) { return svc.status(t(), u(), id, in.to(), in.note()); }
  @RequiresActiveSubscription @PreAuthorize(BOSS) @PostMapping("/deliveries/{id}/charge-override") DeliveryView override(@PathVariable UUID id, @Valid @RequestBody DeliveryOverrideIn in) { return svc.overrideCharge(t(), u(), id, in); }

  @PreAuthorize(BOSS) @GetMapping("/outlets/{id}/rider-offers") RiderOfferSettings offerSettings(@PathVariable UUID id) { return svc.offerSettings(t(), id); }
  @RequiresActiveSubscription @PreAuthorize("hasRole('OWNER')") @PutMapping("/outlets/{id}/rider-offers") RiderOfferSettings saveOfferSettings(@PathVariable UUID id, @Valid @RequestBody RiderOfferSettingsIn in) { return svc.saveOfferSettings(t(), u(), id, in); }
  @PreAuthorize(TAKERS) @GetMapping("/delivery-offers") List<OpenOfferView> openOffers(@RequestParam UUID outletId) { return svc.openOffers(t(), outletId); }
}
