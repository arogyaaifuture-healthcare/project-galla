package app.galla.insights;

import app.galla.insights.InsightsDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Ask Galla: questions about sales, answered from the restaurant's own reports. Owners and managers only. */
@RestController @RequestMapping("/api/v1/insights") @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
class InsightsController {
  private final AskService svc;
  InsightsController(AskService svc) { this.svc = svc; }
  private static UUID t() { return CurrentUser.get().tenantId(); }

  @GetMapping("/status") Status status(@RequestParam UUID outletId) { return svc.status(t(), outletId); }
  @GetMapping("/quick/{id}") Answer quick(@PathVariable String id, @RequestParam UUID outletId) { return svc.quick(t(), outletId, id); }
  @RequiresActiveSubscription @PostMapping("/ask") Answer ask(@Valid @RequestBody AskIn in) { return svc.ask(t(), CurrentUser.get().userId(), in.outletId(), in.question()); }
}
