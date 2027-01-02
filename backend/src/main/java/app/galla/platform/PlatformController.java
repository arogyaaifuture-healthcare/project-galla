package app.galla.platform;
import app.galla.security.CurrentUser;
import app.galla.subscription.SubscriptionModels.Plan;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Platform console API. Money-related actions are SUPER_ADMIN only. */
@RestController @RequestMapping("/api/v1/platform")
public class PlatformController {
  public record LoginRequest(@NotBlank @Email String email, @NotBlank String password) {}
  public record RejectRequest(@NotBlank @Size(min = 3, max = 300) String reason) {}
  public record PlanPatch(@Size(min = 1, max = 80) String name, @Pattern(regexp = "^\\d{1,8}(\\.\\d{1,2})?$") String priceMonthly, @Pattern(regexp = "^\\d{1,8}(\\.\\d{1,2})?$") String priceQuarterly, @Pattern(regexp = "^\\d{1,8}(\\.\\d{1,2})?$") String priceYearly,
      @Min(0) @Max(365) Integer trialDays, @Min(1) @Max(1000) Integer maxUsers, @Min(1) @Max(1000) Integer maxOutlets, Boolean active, Map<String, Integer> roleLimits, Map<String, Boolean> features) {}
  public record PlanCreate(@NotBlank @Pattern(regexp = "^[A-Za-z0-9_]{2,30}$") String code, @NotBlank @Size(max = 80) String name,
      @NotBlank @Pattern(regexp = "^\\d{1,8}(\\.\\d{1,2})?$") String priceMonthly, @Pattern(regexp = "^\\d{1,8}(\\.\\d{1,2})?$") String priceQuarterly, @NotBlank @Pattern(regexp = "^\\d{1,8}(\\.\\d{1,2})?$") String priceYearly,
      @Min(0) @Max(365) int trialDays, @Min(1) @Max(1000) int maxUsers, @Min(1) @Max(1000) int maxOutlets, Map<String, @Min(0) @Max(1000) Integer> roleLimits, Map<String, Boolean> features) {}
  public record NewStaff(@NotBlank @jakarta.validation.constraints.Email String email, @NotBlank @Size(max = 120) String name, @NotBlank @Pattern(regexp = "^(SUPPORT|SUPER_ADMIN)$") String role, @NotBlank @Size(min = 12, max = 128) String password) {}
  public record ActiveRequest(boolean active) {}
  public record DaysRequest(@Min(1) @Max(90) int days, @NotBlank @Size(min = 3, max = 300) String reason) {}
  public record ReasonRequest(@NotBlank @Size(min = 3, max = 300) String reason) {}
  public record OtpRequest(@NotBlank @jakarta.validation.constraints.Email String email) {}
  public record OtpVerify(@NotBlank @jakarta.validation.constraints.Email String email, @NotBlank @Size(min = 6, max = 6) @Pattern(regexp = "^\\d{6}$") String code) {}
  public record SecondFactorRequest(@NotBlank String challenge, @NotBlank String code) {}
  public record CodeRequest(@NotBlank @Size(max = 20) String code) {}
  public record DisableRequest(@Size(max = 200) String password, @NotBlank @Size(max = 20) String code) {}
  public record Me(UUID id, String role) {}

  private static final String ADMIN = "hasRole('SUPER_ADMIN')";
  private final PlatformOtpService otp; private final PlatformAuthService auth; private final PlatformBillingService billing;
  private final PlatformTwoFactorService twoFactor; private final PlatformStaffService staff;
  public PlatformController(PlatformOtpService otp, PlatformAuthService auth, PlatformBillingService billing, PlatformTwoFactorService twoFactor, PlatformStaffService staff) { this.otp = otp; this.auth = auth; this.billing = billing; this.twoFactor = twoFactor; this.staff = staff; }

  @PostMapping("/auth/login") PlatformAuthService.Login login(@Valid @RequestBody LoginRequest r) { return auth.login(r.email(), r.password()); }
  @PostMapping("/auth/otp/request") @ResponseStatus(org.springframework.http.HttpStatus.ACCEPTED) Map<String, Boolean> otpRequest(@Valid @RequestBody OtpRequest r) { otp.request(r.email()); return Map.of("sent", true); }
  @PostMapping("/auth/otp/verify") PlatformAuthService.Login otpVerify(@Valid @RequestBody OtpVerify r) { return otp.verify(r.email(), r.code()); }
  @PostMapping("/auth/2fa") PlatformAuthService.Login secondFactor(@Valid @RequestBody SecondFactorRequest r) { return auth.verifySecondFactor(r.challenge(), r.code()); }
  @GetMapping("/2fa") PlatformTwoFactorService.Status twoFactorStatus() { return twoFactor.status(CurrentUser.Platform.get().userId()); }
  @PostMapping("/2fa/setup") PlatformTwoFactorService.Setup twoFactorSetup() { return twoFactor.setup(CurrentUser.Platform.get().userId()); }
  @PostMapping("/2fa/enable") Map<String, List<String>> twoFactorEnable(@Valid @RequestBody CodeRequest r) { return Map.of("recoveryCodes", twoFactor.enable(CurrentUser.Platform.get().userId(), r.code())); }
  @PostMapping("/2fa/disable") void twoFactorDisable(@Valid @RequestBody DisableRequest r) { twoFactor.disable(CurrentUser.Platform.get().userId(), r.password(), r.code()); }
  @GetMapping("/me") Me me() { var p = CurrentUser.Platform.get(); return new Me(p.userId(), p.role()); }

  @GetMapping("/claims") @PreAuthorize(ADMIN) List<Map<String, Object>> claims(@RequestParam(required = false) String status) { return billing.claims(status); }
  @PostMapping("/claims/{id}/confirm") @PreAuthorize(ADMIN) void confirm(@PathVariable UUID id) { billing.confirm(id, CurrentUser.Platform.get().userId()); }
  @PostMapping("/claims/{id}/reject") @PreAuthorize(ADMIN) void reject(@PathVariable UUID id, @Valid @RequestBody RejectRequest r) { billing.reject(id, CurrentUser.Platform.get().userId(), r.reason()); }

  @GetMapping("/settings") @PreAuthorize(ADMIN) Map<String, String> settings() { return billing.settings(); }
  @PutMapping("/settings") @PreAuthorize(ADMIN) Map<String, String> putSettings(@RequestBody Map<String, String> body) { return billing.updateSettings(CurrentUser.Platform.get().userId(), body); }

  @GetMapping("/plans") @PreAuthorize(ADMIN) List<Plan> plans() { return billing.plans(); }
  @PatchMapping("/plans/{id}") @PreAuthorize(ADMIN)
  Plan patchPlan(@PathVariable UUID id, @Valid @RequestBody PlanPatch p) { return billing.updatePlan(CurrentUser.Platform.get().userId(), id, p.name(), p.priceMonthly(), p.priceQuarterly(), p.priceYearly(), p.trialDays(), p.maxUsers(), p.maxOutlets(), p.active(), p.roleLimits(), p.features()); }
  @DeleteMapping("/plans/{id}") @PreAuthorize(ADMIN) void deletePlan(@PathVariable UUID id) { billing.deletePlan(CurrentUser.Platform.get().userId(), id); }
  @GetMapping("/mail-log") @PreAuthorize(ADMIN) Map<String, Object> mailLog() { return billing.mailLog(); }
  @PostMapping("/mail-log/{id}/retry") @PreAuthorize(ADMIN) void retryMail(@PathVariable UUID id) { billing.retryMail(CurrentUser.Platform.get().userId(), id); }
  @GetMapping("/tenants") @PreAuthorize(ADMIN) List<Map<String, Object>> tenants(@RequestParam(required = false) String q, @RequestParam(required = false) String status) { return billing.restaurants(q, status); }

  @GetMapping("/dashboard") @PreAuthorize(ADMIN) Map<String, Object> dashboard() { return billing.dashboard(); }
  @PostMapping("/tenants/{id}/extend-trial") @PreAuthorize(ADMIN) Map<String, Object> extend(@PathVariable UUID id, @Valid @RequestBody DaysRequest r) { return Map.of("trialEndsAt", billing.extendTrial(CurrentUser.Platform.get().userId(), id, r.days(), r.reason()).toString()); }
  @PostMapping("/tenants/{id}/suspend") @PreAuthorize(ADMIN) void suspend(@PathVariable UUID id, @Valid @RequestBody ReasonRequest r) { billing.suspendRestaurant(CurrentUser.Platform.get().userId(), id, r.reason()); }
  @PostMapping("/tenants/{id}/reactivate") @PreAuthorize(ADMIN) void reactivate(@PathVariable UUID id, @Valid @RequestBody ReasonRequest r) { billing.reactivateRestaurant(CurrentUser.Platform.get().userId(), id, r.reason()); }

  @PostMapping("/plans") @PreAuthorize(ADMIN) @org.springframework.web.bind.annotation.ResponseStatus(HttpStatus.CREATED)
  Plan createPlan(@Valid @RequestBody PlanCreate p) { return billing.createPlan(CurrentUser.Platform.get().userId(), p.code(), p.name(), p.priceMonthly(), p.priceQuarterly(), p.priceYearly(), p.trialDays(), p.maxUsers(), p.maxOutlets(), p.roleLimits(), p.features()); }

  @GetMapping("/users") @PreAuthorize(ADMIN) List<Map<String, Object>> staff() {
    return staff.list().stream().map(u -> Map.<String, Object>of("id", u.id(), "email", u.email(), "name", u.name(), "role", u.role(), "status", u.status(), "twoFactor", u.totpEnabled())).toList();
  }
  @PostMapping("/users") @PreAuthorize(ADMIN) @org.springframework.web.bind.annotation.ResponseStatus(HttpStatus.CREATED)
  Map<String, Object> createStaff(@Valid @RequestBody NewStaff s) { return Map.of("id", staff.create(CurrentUser.Platform.get().userId(), s.email(), s.name(), s.role(), s.password())); }
  @PatchMapping("/users/{id}") @PreAuthorize(ADMIN) void setStaffActive(@PathVariable UUID id, @Valid @RequestBody ActiveRequest r) { staff.setActive(CurrentUser.Platform.get().userId(), id, r.active()); }
}
