package app.galla.purchasing;

import app.galla.purchasing.PurchasingDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Purchase orders, goods receipts, vendor payments and returns. */
@RestController @RequestMapping("/api/v1/purchasing")
class PurchasingController {
  private static final String READ = "hasAnyRole('OWNER','MANAGER','INVENTORY','ACCOUNTANT')", WRITE = "hasAnyRole('OWNER','MANAGER','INVENTORY')", MONEY = "hasAnyRole('OWNER','MANAGER','ACCOUNTANT')";
  private final PurchasingService svc;
  PurchasingController(PurchasingService svc) { this.svc = svc; }
  private static UUID t() { return CurrentUser.get().tenantId(); }
  private static UUID u() { return CurrentUser.get().userId(); }

  @PreAuthorize(READ) @GetMapping("/orders") List<PoSummary> orders(@RequestParam UUID outletId, @RequestParam(required = false) String status) { return svc.pos(t(), outletId, status); }
  @PreAuthorize(READ) @GetMapping("/orders/{id}") PoView order(@PathVariable UUID id) { return svc.po(t(), id); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PostMapping("/orders") @ResponseStatus(HttpStatus.CREATED) PoView addOrder(@Valid @RequestBody PoIn in) { return svc.createPo(t(), u(), in); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PutMapping("/orders/{id}") PoView changeOrder(@PathVariable UUID id, @Valid @RequestBody PoIn in) { return svc.updatePo(t(), u(), id, in); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PostMapping("/orders/{id}/send") PoView sendOrder(@PathVariable UUID id) { return svc.sendPo(t(), u(), id); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PostMapping("/orders/{id}/cancel") PoView cancelOrder(@PathVariable UUID id, @Valid @RequestBody PurchaseReasonIn in) { return svc.cancelPo(t(), u(), id, in.reason()); }

  @PreAuthorize(READ) @GetMapping("/receipts") List<GrnSummary> receipts(@RequestParam UUID outletId, @RequestParam(required = false) String status) { return svc.grns(t(), outletId, status); }
  @PreAuthorize(READ) @GetMapping("/receipts/{id}") GrnView receipt(@PathVariable UUID id) { return svc.grn(t(), id); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PostMapping("/receipts") @ResponseStatus(HttpStatus.CREATED) GrnView addReceipt(@Valid @RequestBody GrnIn in) { return svc.createGrn(t(), u(), in); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PutMapping("/receipts/{id}") GrnView changeReceipt(@PathVariable UUID id, @Valid @RequestBody GrnIn in) { return svc.updateGrn(t(), u(), id, in); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @DeleteMapping("/receipts/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) void deleteReceipt(@PathVariable UUID id) { svc.deleteGrn(t(), u(), id); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PostMapping("/receipts/{id}/post") GrnView postReceipt(@PathVariable UUID id) { return svc.postGrn(t(), u(), id); }
  @RequiresActiveSubscription @PreAuthorize("hasAnyRole('OWNER','MANAGER')") @PostMapping("/receipts/{id}/void") GrnView voidReceipt(@PathVariable UUID id, @Valid @RequestBody PurchaseReasonIn in) { return svc.voidGrn(t(), u(), id, in.reason()); }

  @PreAuthorize(READ) @GetMapping("/payments") List<VendorPaymentView> payments(@RequestParam(required = false) UUID vendorId) { return svc.payments(t(), vendorId); }
  @RequiresActiveSubscription @PreAuthorize(MONEY) @PostMapping("/payments") @ResponseStatus(HttpStatus.CREATED) VendorPaymentView pay(@Valid @RequestBody VendorPaymentIn in) { return svc.pay(t(), u(), in); }
  @RequiresActiveSubscription @PreAuthorize(MONEY) @PostMapping("/payments/{id}/void") VendorPaymentView voidPayment(@PathVariable UUID id) { return svc.voidPayment(t(), u(), id); }
  @PreAuthorize(READ) @GetMapping("/payables") Payables payables(@RequestParam UUID outletId, @RequestParam(required = false) UUID vendorId) { return svc.payables(t(), outletId, vendorId); }

  @PreAuthorize(READ) @GetMapping("/returns") List<ReturnView> returns(@RequestParam UUID outletId) { return svc.returns(t(), outletId); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PostMapping("/returns") @ResponseStatus(HttpStatus.CREATED) ReturnView addReturn(@Valid @RequestBody ReturnIn in) { return svc.returnToVendor(t(), u(), in); }
}
