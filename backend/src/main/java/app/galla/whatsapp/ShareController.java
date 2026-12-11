package app.galla.whatsapp;

import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import app.galla.whatsapp.WhatsappDtos.*;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Sharing a bill with the customer and recording their WhatsApp consent. */
@RestController @RequestMapping("/api/v1")
public class ShareController {
  private final ShareService shares;
  ShareController(ShareService shares) { this.shares = shares; }

  @RequiresActiveSubscription @PreAuthorize("hasAnyRole('OWNER','MANAGER','CASHIER')") @PostMapping("/bills/{id}/share-link") @ResponseStatus(HttpStatus.CREATED)
  ShareOut create(@PathVariable UUID id, @Valid @RequestBody ShareIn in) { var c = CurrentUser.get(); return shares.createLink(c.tenantId(), c.userId(), id, in); }
  @RequiresActiveSubscription @PreAuthorize("hasAnyRole('OWNER','MANAGER')") @DeleteMapping("/bills/{id}/share-links") @ResponseStatus(HttpStatus.NO_CONTENT)
  void revoke(@PathVariable UUID id) { var c = CurrentUser.get(); shares.revokeLinks(c.tenantId(), c.userId(), id); }
  @PreAuthorize("hasAnyRole('OWNER','MANAGER','CASHIER')") @GetMapping("/consents")
  ConsentView consent(@RequestParam UUID outletId, @RequestParam String phone) { return shares.consent(CurrentUser.get().tenantId(), outletId, phone); }
  @RequiresActiveSubscription @PreAuthorize("hasAnyRole('OWNER','MANAGER','CASHIER')") @PostMapping("/consents") @ResponseStatus(HttpStatus.CREATED)
  ConsentView record(@RequestParam UUID outletId, @Valid @RequestBody ConsentIn in) { var c = CurrentUser.get(); return shares.recordConsent(c.tenantId(), c.userId(), outletId, in); }
}
