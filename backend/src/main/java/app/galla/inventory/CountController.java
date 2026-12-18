package app.galla.inventory;

import app.galla.inventory.CountDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Stock counts (four-eyes approval) and stock reports. */
@RestController @RequestMapping("/api/v1/inventory")
class CountController {
  private static final String READ = "hasAnyRole('OWNER','MANAGER','INVENTORY','ACCOUNTANT')", WRITE = "hasAnyRole('OWNER','MANAGER','INVENTORY')", ADMIN = "hasAnyRole('OWNER','MANAGER')";
  private final CountService svc;
  CountController(CountService svc) { this.svc = svc; }
  private static UUID t() { return CurrentUser.get().tenantId(); }
  private static UUID u() { return CurrentUser.get().userId(); }

  @PreAuthorize(READ) @GetMapping("/counts") List<CountRow> counts(@RequestParam UUID outletId) { return svc.list(t(), outletId); }
  @PreAuthorize(READ) @GetMapping("/counts/{id}") CountView count(@PathVariable UUID id) { return svc.get(t(), id); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PostMapping("/counts") @ResponseStatus(HttpStatus.CREATED) CountView start(@Valid @RequestBody CountIn in) { return svc.start(t(), u(), in); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PutMapping("/counts/{id}/lines") CountView lines(@PathVariable UUID id, @Valid @RequestBody CountLinesIn in) { return svc.saveLines(t(), u(), id, in); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PostMapping("/counts/{id}/submit") CountView submit(@PathVariable UUID id) { return svc.submit(t(), u(), id); }
  @RequiresActiveSubscription @PreAuthorize(ADMIN) @PostMapping("/counts/{id}/approve") CountView approve(@PathVariable UUID id) { return svc.approve(t(), u(), id); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PostMapping("/counts/{id}/cancel") CountView cancel(@PathVariable UUID id) { return svc.cancel(t(), u(), id); }

  @PreAuthorize(READ) @GetMapping("/reports/wastage") List<WastageRow> wastage(@RequestParam UUID outletId, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) { return svc.wastage(t(), outletId, from, to); }
  @PreAuthorize(READ) @GetMapping("/reports/purchases") List<PurchaseRow> purchases(@RequestParam UUID outletId, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) { return svc.purchases(t(), outletId, from, to); }
  @PreAuthorize(READ) @GetMapping("/reports/consumption") List<ConsumptionRow> consumption(@RequestParam UUID outletId, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) { return svc.consumption(t(), outletId, from, to); }
  @PreAuthorize(READ) @GetMapping("/reports/dead-stock") List<DeadStockRow> deadStock(@RequestParam UUID outletId, @RequestParam(defaultValue = "30") int days) { return svc.deadStock(t(), outletId, days); }
}
