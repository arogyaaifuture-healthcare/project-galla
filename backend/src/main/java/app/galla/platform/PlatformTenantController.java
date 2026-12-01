package app.galla.platform;

import app.galla.security.CurrentUser;
import app.galla.subscription.SubscriptionDtos.InvoiceView;
import app.galla.subscription.SubscriptionService;
import app.galla.user.UserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Restaurant-level platform operations: onboarding, detail, users, plan, invoices and manual payments (plan 18.9). */
@RestController @RequestMapping("/api/v1/platform")
public class PlatformTenantController {
  public record OnboardBody(@NotBlank @Size(max = 120) String restaurantName, @NotBlank @Size(max = 120) String ownerName, @NotBlank @Email @Size(max = 200) String ownerEmail,
      @Size(max = 20) String ownerPhone, UUID planId, @Size(max = 120) String outletName, @Size(max = 60) String timezone) {}
  public record UserActionBody(@NotBlank @Size(min = 3, max = 300) String reason) {}
  public record ChangePlanBody(@NotNull UUID planId, boolean immediate, @NotBlank @Size(min = 3, max = 300) String reason) {}
  public record GraceBody(@Min(0) @Max(60) int days, @NotBlank @Size(min = 3, max = 300) String reason) {}
  public record InvoiceBody(@NotNull @Pattern(regexp = "MONTHLY|QUARTERLY|YEARLY") String cycle) {}
  public record PaymentBody(@NotBlank @Pattern(regexp = "BANK_TRANSFER|UPI|CARD|CASH|OTHER") String method, @NotBlank @Pattern(regexp = "^\\d{1,8}(\\.\\d{1,2})?$") String amount,
      @Size(max = 80) String reference, @NotNull Instant receivedAt, @Size(max = 300) String notes) {}
  public record ApproveBody(boolean startTrial, @Size(max = 300) String note) {}
  public record VoidBody(@NotBlank @Size(min = 3, max = 300) String reason) {}

  private static final String ADMIN = "hasRole('SUPER_ADMIN')";
  private final PlatformTenantService tenants; private final PlatformBillingService billing; private final SubscriptionService subscriptions;
  public PlatformTenantController(PlatformTenantService tenants, PlatformBillingService billing, SubscriptionService subscriptions) { this.tenants = tenants; this.billing = billing; this.subscriptions = subscriptions; }
  private static UUID me() { return CurrentUser.Platform.get().userId(); }

  @PostMapping("/tenants") @PreAuthorize(ADMIN) @ResponseStatus(HttpStatus.CREATED)
  PlatformTenantService.Onboarded onboard(@Valid @RequestBody OnboardBody b) {
    return tenants.onboard(me(), new PlatformTenantService.OnboardRequest(b.restaurantName(), b.ownerName(), b.ownerEmail(), b.ownerPhone(), b.planId(), b.outletName(), b.timezone()));
  }
  @PostMapping("/tenants/{id}/approve") @PreAuthorize(ADMIN) void approve(@PathVariable UUID id, @Valid @RequestBody ApproveBody b) { tenants.approve(me(), id, b.startTrial(), b.note()); }
  @PostMapping("/tenants/{id}/reject") @PreAuthorize(ADMIN) void reject(@PathVariable UUID id, @Valid @RequestBody UserActionBody b) { tenants.reject(me(), id, b.reason()); }
  @GetMapping("/tenants/{id}") @PreAuthorize(ADMIN) Map<String, Object> detail(@PathVariable UUID id) { return tenants.detail(id); }
  @GetMapping("/tenants/{id}/users") @PreAuthorize(ADMIN) List<UserRepository.Member> users(@PathVariable UUID id) { return tenants.users(id); }
  @PostMapping("/tenants/{id}/users/{userId}/disable") @PreAuthorize(ADMIN) void disable(@PathVariable UUID id, @PathVariable UUID userId, @Valid @RequestBody UserActionBody b) { tenants.setUserActive(me(), id, userId, false, b.reason()); }
  @PostMapping("/tenants/{id}/users/{userId}/enable") @PreAuthorize(ADMIN) void enable(@PathVariable UUID id, @PathVariable UUID userId, @Valid @RequestBody UserActionBody b) { tenants.setUserActive(me(), id, userId, true, b.reason()); }
  @PostMapping("/tenants/{id}/users/{userId}/reset-password") @PreAuthorize(ADMIN)
  Map<String, String> resetPassword(@PathVariable UUID id, @PathVariable UUID userId, @Valid @RequestBody UserActionBody b) { return Map.of("temporaryPassword", tenants.resetPassword(me(), id, userId, b.reason())); }

  @PostMapping("/tenants/{id}/subscription/change-plan") @PreAuthorize(ADMIN) void changePlan(@PathVariable UUID id, @Valid @RequestBody ChangePlanBody b) { tenants.changePlan(me(), id, b.planId(), b.immediate(), b.reason()); }
  @PostMapping("/tenants/{id}/subscription/grace") @PreAuthorize(ADMIN) void grace(@PathVariable UUID id, @Valid @RequestBody GraceBody b) { tenants.setGrace(me(), id, b.days(), b.reason()); }
  @PostMapping("/tenants/{id}/subscription/cancel") @PreAuthorize(ADMIN) void cancel(@PathVariable UUID id, @Valid @RequestBody UserActionBody b) { tenants.cancel(me(), id, b.reason()); }
  @PostMapping("/tenants/{id}/subscription/restart") @PreAuthorize(ADMIN) void restart(@PathVariable UUID id, @Valid @RequestBody UserActionBody b) { tenants.restart(me(), id, b.reason()); }

  @GetMapping("/invoices") @PreAuthorize(ADMIN) List<Map<String, Object>> invoices(@RequestParam(required = false) String status, @RequestParam(required = false) UUID tenantId) { return billing.invoiceList(status, tenantId); }
  @PostMapping("/tenants/{id}/invoices") @PreAuthorize(ADMIN) @ResponseStatus(HttpStatus.CREATED) InvoiceView issue(@PathVariable UUID id, @Valid @RequestBody InvoiceBody b) { return subscriptions.issueInvoiceForPlatform(id, me(), b.cycle()); }
  @PostMapping("/invoices/{id}/payments") @PreAuthorize(ADMIN) @ResponseStatus(HttpStatus.CREATED)
  void pay(@PathVariable UUID id, @Valid @RequestBody PaymentBody b) { billing.recordPayment(me(), id, b.method(), b.amount(), b.reference(), b.receivedAt(), b.notes()); }
  @PostMapping("/invoices/{id}/void") @PreAuthorize(ADMIN) void voidInvoice(@PathVariable UUID id, @Valid @RequestBody VoidBody b) { billing.voidInvoice(me(), id, b.reason()); }
}
