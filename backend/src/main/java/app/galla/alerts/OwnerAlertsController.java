package app.galla.alerts;

import app.galla.alerts.AlertsDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Owner alerts and the daily owner summary. Owners change everything; managers can look. */
@RestController @RequestMapping("/api/v1/owner-alerts")
class OwnerAlertsController {
  private static final String OWNER = "hasRole('OWNER')", SEE = "hasAnyRole('OWNER','MANAGER')";
  private final OwnerAlertsService svc;
  OwnerAlertsController(OwnerAlertsService svc) { this.svc = svc; }
  private static UUID t() { return CurrentUser.get().tenantId(); }
  private static UUID u() { return CurrentUser.get().userId(); }

  @PreAuthorize(SEE) @GetMapping("/settings") SettingsView settings(@RequestParam UUID outletId) { return svc.settings(t(), outletId); }
  @RequiresActiveSubscription @PreAuthorize(OWNER) @PutMapping("/settings") SettingsView save(@RequestParam UUID outletId, @Valid @RequestBody SettingsIn in) { return svc.saveSettings(t(), u(), outletId, in); }
  @PreAuthorize(SEE) @GetMapping("/recipients") RecipientsView recipients() { return svc.recipients(t()); }
  @RequiresActiveSubscription @PreAuthorize(OWNER) @PutMapping("/recipients") RecipientsView saveRecipients(@Valid @RequestBody RecipientsIn in) { return svc.saveRecipients(t(), u(), in); }
  @PreAuthorize(SEE) @GetMapping("/log") List<LogRow> log() { return svc.log(t()); }
  @RequiresActiveSubscription @PreAuthorize(OWNER) @PostMapping("/test") TestOut test(@RequestParam UUID outletId) { return svc.test(t(), u(), outletId); }
}
