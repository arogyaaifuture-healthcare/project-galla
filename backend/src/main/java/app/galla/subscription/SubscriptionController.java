package app.galla.subscription;
import app.galla.security.CurrentUser;
import app.galla.subscription.SubscriptionDtos.*;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Only the restaurant owner and managers see or pay the subscription. */
@RestController @RequestMapping("/api/v1/subscription") @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
public class SubscriptionController {
  private final SubscriptionService service;
  public SubscriptionController(SubscriptionService service) { this.service = service; }
  @GetMapping SubscriptionView view() { return service.view(CurrentUser.get().tenantId()); }
  @GetMapping("/invoices") java.util.List<InvoiceDetail> invoices() { return service.invoices(CurrentUser.get().tenantId()); }
  @GetMapping("/plans") java.util.List<PlanOption> plans() { return service.plans(CurrentUser.get().tenantId()); }
  @app.galla.subscription.AllowedWhenInactive @PostMapping("/plan") @PreAuthorize("hasRole('OWNER')") void changePlan(@jakarta.validation.Valid @RequestBody ChangePlanRequest r) { var c = CurrentUser.get(); service.changePlan(c.tenantId(), c.userId(), r.planId()); }
  @app.galla.subscription.AllowedWhenInactive @PostMapping("/cancel") @PreAuthorize("hasRole('OWNER')") void cancel() { var c = CurrentUser.get(); service.cancel(c.tenantId(), c.userId()); }
  @app.galla.subscription.AllowedWhenInactive @PostMapping("/resume") @PreAuthorize("hasRole('OWNER')") void resume() { var c = CurrentUser.get(); service.resume(c.tenantId(), c.userId()); }
  @app.galla.subscription.AllowedWhenInactive @PostMapping("/invoices") @PreAuthorize("hasRole('OWNER')") InvoiceView invoice(@Valid @RequestBody InvoiceRequest r) { var c = CurrentUser.get(); return service.requestInvoice(c.tenantId(), c.userId(), r.cycle()); }
  @app.galla.subscription.AllowedWhenInactive @PostMapping("/invoices/{id}/claim") @PreAuthorize("hasRole('OWNER')") @ResponseStatus(HttpStatus.CREATED)
  ClaimView claim(@PathVariable UUID id, @Valid @RequestBody ClaimRequest r) { var c = CurrentUser.get(); return service.submitClaim(c.tenantId(), c.userId(), id, r.utr()); }
}
