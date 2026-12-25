package app.galla.inventory;

import app.galla.inventory.StockAlertDtos.*;
import app.galla.inventory.StockOpsDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Food cost per menu item and the low-stock email. */
@RestController @RequestMapping("/api/v1/inventory")
class StockInsightsController {
  private static final String READ = "hasAnyRole('OWNER','MANAGER','INVENTORY','ACCOUNTANT')", ADMIN = "hasAnyRole('OWNER','MANAGER')";
  private final StockInsightsService svc;
  StockInsightsController(StockInsightsService svc) { this.svc = svc; }
  private static UUID t() { return CurrentUser.get().tenantId(); }
  private static UUID u() { return CurrentUser.get().userId(); }

  @PreAuthorize(READ) @GetMapping("/reports/food-cost") List<FoodCostRow> foodCost(@RequestParam UUID outletId) { return svc.foodCost(t(), outletId); }
  @PreAuthorize(READ) @GetMapping("/reports/menu-profit")
  MenuProfitReport menuProfit(@RequestParam UUID outletId, @RequestParam(defaultValue = "30") int days) { return svc.menuProfit(t(), outletId, days); }
  @PreAuthorize(READ) @GetMapping("/reports/price-alerts")
  PriceAlertReport priceAlerts(@RequestParam UUID outletId, @RequestParam(defaultValue = "30") int days, @RequestParam(defaultValue = "60") int minMargin) { return svc.priceAlerts(t(), outletId, days, minMargin); }
  @PreAuthorize(READ) @GetMapping("/reports/variance")
  VarianceReport variance(@RequestParam UUID outletId, @RequestParam @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate from,
                          @RequestParam @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate to) { return svc.variance(t(), outletId, from, to); }
  @PreAuthorize(READ) @GetMapping("/low-stock-alert") LowStockSettingsView settings(@RequestParam UUID outletId) { return svc.lowSettings(t(), outletId); }
  @RequiresActiveSubscription @PreAuthorize(ADMIN) @PutMapping("/low-stock-alert") LowStockSettingsView save(@RequestParam UUID outletId, @Valid @RequestBody LowStockSettingsIn in) { return svc.saveLowSettings(t(), u(), outletId, in); }
  @RequiresActiveSubscription @PreAuthorize(ADMIN) @PostMapping("/low-stock-alert/send") LowStockSendOut send(@RequestParam UUID outletId) { return svc.sendLowNow(t(), u(), outletId); }
}
