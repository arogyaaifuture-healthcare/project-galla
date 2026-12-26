package app.galla.subscription;

import app.galla.subscription.SubscriptionDtos.PublicPlanView;
import java.time.Duration;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The prices on the home page's Pricing pop-up. Public and read-only; the numbers are the ones the super admin sets under Plans. */
@RestController @RequestMapping("/api/v1/public")
public class PublicPlansController {
  private final SubscriptionService service;
  public PublicPlansController(SubscriptionService service) { this.service = service; }

  @GetMapping("/plans")
  ResponseEntity<List<PublicPlanView>> plans() {
    return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic()).body(service.publicPlans());
  }
}
