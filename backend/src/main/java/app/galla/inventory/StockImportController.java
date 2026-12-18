package app.galla.inventory;

import app.galla.inventory.StockOpsDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** CSV import for stock items, opening stock and recipes. Owners, managers and stock-keepers. */
@RestController @RequestMapping("/api/v1/inventory/import")
class StockImportController {
  private static final String WRITE = "hasAnyRole('OWNER','MANAGER','INVENTORY')";
  private final StockImportService svc;
  StockImportController(StockImportService svc) { this.svc = svc; }
  private static UUID t() { return CurrentUser.get().tenantId(); }
  private static UUID u() { return CurrentUser.get().userId(); }

  @RequiresActiveSubscription @PreAuthorize(WRITE) @PostMapping("/items") StockImportResult items(@Valid @RequestBody StockImportIn in) { return svc.items(t(), u(), in); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PostMapping("/opening") StockImportResult opening(@RequestParam UUID outletId, @Valid @RequestBody StockImportIn in) { return svc.opening(t(), u(), outletId, in); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PostMapping("/recipes") StockImportResult recipes(@RequestParam UUID outletId, @Valid @RequestBody StockImportIn in) { return svc.recipes(t(), u(), outletId, in); }
}
