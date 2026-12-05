package app.galla.setup;
import app.galla.security.CurrentUser;
import app.galla.setup.SetupDtos.*;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Thin adapter for tax profiles, kitchen stations and the floor plan. Reads: any signed-in staff; writes: owner/manager. */
@RestController @RequestMapping("/api/v1")
public class SetupController {
  private static final String WRITE = "hasAnyRole('OWNER','MANAGER')";
  private final SetupService svc;
  public SetupController(SetupService svc) { this.svc = svc; }

  @GetMapping("/tax-profiles") List<TaxProfileView> taxProfiles() { return svc.taxProfiles(CurrentUser.get().tenantId()); }
  @RequiresActiveSubscription @PostMapping("/tax-profiles") @PreAuthorize(WRITE) @ResponseStatus(HttpStatus.CREATED)
  TaxProfileView createTax(@Valid @RequestBody TaxProfileIn in) { var c = CurrentUser.get(); return svc.createTaxProfile(c.tenantId(), c.userId(), in); }
  @RequiresActiveSubscription @PatchMapping("/tax-profiles/{id}") @PreAuthorize(WRITE)
  TaxProfileView patchTax(@PathVariable UUID id, @Valid @RequestBody TaxProfilePatch p) { var c = CurrentUser.get(); return svc.updateTaxProfile(c.tenantId(), c.userId(), id, p); }

  @GetMapping("/billing-settings") BillingSettings billingSettings(@RequestParam UUID outletId) { return svc.billingSettings(CurrentUser.get().tenantId(), outletId); }
  @RequiresActiveSubscription @PutMapping("/billing-settings") @PreAuthorize(WRITE)
  BillingSettings saveBillingSettings(@RequestParam UUID outletId, @Valid @RequestBody BillingSettings in) { var c = CurrentUser.get(); return svc.saveBillingSettings(c.tenantId(), c.userId(), c.role(), outletId, in); }

  @GetMapping("/stations") List<StationView> stations(@RequestParam UUID outletId) { return svc.stations(CurrentUser.get().tenantId(), outletId); }
  @RequiresActiveSubscription @PostMapping("/stations") @PreAuthorize(WRITE) @ResponseStatus(HttpStatus.CREATED)
  StationView createStation(@Valid @RequestBody StationIn in) { var c = CurrentUser.get(); return svc.createStation(c.tenantId(), c.userId(), in); }
  @RequiresActiveSubscription @PatchMapping("/stations/{id}") @PreAuthorize(WRITE)
  StationView patchStation(@PathVariable UUID id, @Valid @RequestBody StationPatch p) { var c = CurrentUser.get(); return svc.updateStation(c.tenantId(), c.userId(), id, p); }

  @GetMapping("/floor/areas") List<AreaView> areas(@RequestParam UUID outletId) { return svc.areas(CurrentUser.get().tenantId(), outletId); }
  @RequiresActiveSubscription @PostMapping("/floor/areas") @PreAuthorize(WRITE) @ResponseStatus(HttpStatus.CREATED)
  AreaView createArea(@Valid @RequestBody AreaIn in) { var c = CurrentUser.get(); return svc.createArea(c.tenantId(), c.userId(), in); }
  @RequiresActiveSubscription @PatchMapping("/floor/areas/{id}") @PreAuthorize(WRITE)
  AreaView patchArea(@PathVariable UUID id, @Valid @RequestBody AreaPatch p) { var c = CurrentUser.get(); return svc.updateArea(c.tenantId(), c.userId(), id, p); }
  @GetMapping("/floor/tables") List<TableView> tables(@RequestParam UUID outletId) { return svc.tables(CurrentUser.get().tenantId(), outletId); }
  @RequiresActiveSubscription @PostMapping("/floor/tables") @PreAuthorize(WRITE) @ResponseStatus(HttpStatus.CREATED)
  TableView createTable(@Valid @RequestBody TableIn in) { var c = CurrentUser.get(); return svc.createTable(c.tenantId(), c.userId(), in); }
  @RequiresActiveSubscription @PatchMapping("/floor/tables/{id}") @PreAuthorize(WRITE)
  TableView patchTable(@PathVariable UUID id, @Valid @RequestBody TablePatch p) { var c = CurrentUser.get(); return svc.updateTable(c.tenantId(), c.userId(), id, p); }
}
