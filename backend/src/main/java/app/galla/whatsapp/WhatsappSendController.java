package app.galla.whatsapp;

import app.galla.security.CurrentUser;
import app.galla.subscription.AllowedWhenInactive;
import app.galla.subscription.RequiresActiveSubscription;
import app.galla.whatsapp.WhatsappDtos.ShareIn;
import app.galla.whatsapp.WhatsappMessageRepository.Row;
import app.galla.whatsapp.WhatsappSendService.*;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/v1")
public class WhatsappSendController {
  private static final String STAFF = "hasAnyRole('OWNER','MANAGER','CASHIER')", ADMIN = "hasAnyRole('OWNER','MANAGER')";
  private final WhatsappSendService svc;
  public WhatsappSendController(WhatsappSendService svc) { this.svc = svc; }

  @PreAuthorize(STAFF) @GetMapping("/whatsapp/status") Availability status(@RequestParam UUID outletId) { return svc.availability(CurrentUser.get().tenantId(), outletId); }
  @RequiresActiveSubscription @PreAuthorize(ADMIN) @PutMapping("/outlets/{outletId}/whatsapp-auto") Availability setAuto(@PathVariable UUID outletId, @RequestBody AutoIn in) { var c = CurrentUser.get(); return svc.setAutoSend(c.tenantId(), c.userId(), outletId, in.enabled()); }
  @RequiresActiveSubscription @PreAuthorize(STAFF) @PostMapping("/bills/{id}/whatsapp") @ResponseStatus(HttpStatus.CREATED)
  Queued send(@PathVariable UUID id, @Valid @RequestBody ShareIn in) { var c = CurrentUser.get(); return svc.queue(c.tenantId(), c.userId(), id, in); }
  @PreAuthorize(STAFF) @GetMapping("/bills/{id}/whatsapp") List<Row> sent(@PathVariable UUID id) { return svc.forBill(CurrentUser.get().tenantId(), id); }

  /** Meta checks the callback address once with this call. */
  @AllowedWhenInactive @GetMapping("/public/whatsapp/webhook")
  ResponseEntity<String> verify(@RequestParam(name = "hub.mode", required = false) String mode, @RequestParam(name = "hub.verify_token", required = false) String token, @RequestParam(name = "hub.challenge", required = false) String challenge) {
    var ok = svc.verify(mode, token, challenge);
    return ok == null ? ResponseEntity.status(HttpStatus.FORBIDDEN).build() : ResponseEntity.ok(ok);
  }
  /** Meta reports delivered / read / failed here, signed with the app secret. */
  @AllowedWhenInactive @PostMapping("/public/whatsapp/webhook")
  ResponseEntity<Void> webhook(@RequestBody String body, @RequestHeader(name = "X-Hub-Signature-256", required = false) String signature) {
    return svc.webhook(body, signature) ? ResponseEntity.ok().build() : ResponseEntity.status(HttpStatus.FORBIDDEN).build();
  }
}
