package app.galla.inventory;

import app.galla.inventory.InventoryDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Stock items, vendors and the stock ledger (plan section 26). Staff who manage stock only. */
@RestController @RequestMapping("/api/v1")
class InventoryController {
  private static final String READ = "hasAnyRole('OWNER','MANAGER','INVENTORY','ACCOUNTANT')", WRITE = "hasAnyRole('OWNER','MANAGER','INVENTORY')", ADMIN = "hasAnyRole('OWNER','MANAGER')";
  record IdOut(UUID id) {}
  private final InventoryService svc;
  InventoryController(InventoryService svc) { this.svc = svc; }
  private static UUID t() { return CurrentUser.get().tenantId(); }
  private static UUID u() { return CurrentUser.get().userId(); }

  @PreAuthorize(READ) @GetMapping("/inventory/units") List<UnitView> units() { return svc.units(); }
  @PreAuthorize(READ) @GetMapping("/inventory/categories") List<CategoryView> categories() { return svc.categories(t()); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PostMapping("/inventory/categories") @ResponseStatus(HttpStatus.CREATED) CategoryView addCategory(@Valid @RequestBody CategoryIn in) { return svc.addCategory(t(), u(), in); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PatchMapping("/inventory/categories/{id}") CategoryView changeCategory(@PathVariable UUID id, @Valid @RequestBody CategoryPatch in) { return svc.changeCategory(t(), u(), id, in); }

  @PreAuthorize(READ) @GetMapping("/inventory/vendors") List<VendorView> vendors() { return svc.vendors(t()); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PostMapping("/inventory/vendors") @ResponseStatus(HttpStatus.CREATED) VendorView addVendor(@Valid @RequestBody VendorIn in) { return svc.addVendor(t(), u(), in); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PatchMapping("/inventory/vendors/{id}") VendorView changeVendor(@PathVariable UUID id, @Valid @RequestBody VendorPatch in) { return svc.changeVendor(t(), u(), id, in); }

  @PreAuthorize(READ) @GetMapping("/inventory/items")
  List<StockRow> items(@RequestParam UUID outletId, @RequestParam(required = false) String q, @RequestParam(defaultValue = "false") boolean low, @RequestParam(defaultValue = "false") boolean inactive) { return svc.items(t(), outletId, q, low, inactive); }
  @PreAuthorize(READ) @GetMapping("/inventory/summary") Summary summary(@RequestParam UUID outletId) { return svc.summary(t(), outletId); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PostMapping("/inventory/items") @ResponseStatus(HttpStatus.CREATED) IdOut addItem(@Valid @RequestBody ItemIn in) { return new IdOut(svc.addItem(t(), u(), in)); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PatchMapping("/inventory/items/{id}") IdOut changeItem(@PathVariable UUID id, @Valid @RequestBody ItemPatch in) { svc.changeItem(t(), u(), id, in); return new IdOut(id); }
  @PreAuthorize(READ) @GetMapping("/inventory/items/{id}/movements") List<MovementView> movements(@PathVariable UUID id, @RequestParam UUID outletId) { return svc.movements(t(), outletId, id); }

  @RequiresActiveSubscription @PreAuthorize(WRITE) @PostMapping("/inventory/opening") @ResponseStatus(HttpStatus.CREATED) StockRow opening(@Valid @RequestBody OpeningIn in) { return svc.opening(t(), u(), in); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PostMapping("/inventory/wastage") @ResponseStatus(HttpStatus.CREATED) StockRow wastage(@Valid @RequestBody WastageIn in) { return svc.wastage(t(), u(), CurrentUser.get().role(), in); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PostMapping("/inventory/adjustments") @ResponseStatus(HttpStatus.CREATED) StockRow adjust(@Valid @RequestBody AdjustIn in) { return svc.adjust(t(), u(), CurrentUser.get().role(), in); }
  @PreAuthorize(READ) @GetMapping("/inventory/adjustments") List<AdjustmentView> adjustments(@RequestParam UUID outletId) { return svc.adjustments(t(), outletId); }

  @PreAuthorize(READ) @GetMapping("/outlets/{outletId}/inventory-settings") SettingsView settings(@PathVariable UUID outletId) { return svc.settings(t(), outletId); }
  @RequiresActiveSubscription @PreAuthorize(ADMIN) @PutMapping("/outlets/{outletId}/inventory-settings") SettingsView saveSettings(@PathVariable UUID outletId, @Valid @RequestBody SettingsIn in) { return svc.saveSettings(t(), u(), outletId, in); }
}
