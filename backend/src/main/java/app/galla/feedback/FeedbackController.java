package app.galla.feedback;
import app.galla.feedback.FeedbackDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.AllowedWhenInactive;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
/** Owners and managers read what customers said and set the Google review link; customers answer from the public bill page. */
@RestController @RequestMapping("/api/v1")
public class FeedbackController {
  private final FeedbackService svc;
  public FeedbackController(FeedbackService svc) { this.svc = svc; }
  @GetMapping("/feedback") @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
  FeedbackReport report(@RequestParam UUID outletId, @RequestParam(defaultValue = "30") int days) { return svc.report(CurrentUser.get().tenantId(), outletId, days); }
  @RequiresActiveSubscription @PutMapping("/feedback/review-link") @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
  ReviewLink setLink(@RequestParam UUID outletId, @Valid @RequestBody ReviewLinkIn in) { var c = CurrentUser.get(); return svc.setReviewLink(c.tenantId(), c.userId(), outletId, in.url()); }

  @AllowedWhenInactive @GetMapping("/public/bills/{token}/feedback")
  ResponseEntity<PublicFeedback> mine(@PathVariable String token) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(svc.forCustomer(token)); }
  @AllowedWhenInactive @PostMapping("/public/bills/{token}/feedback")
  ResponseEntity<PublicFeedback> give(@PathVariable String token, @Valid @RequestBody GiveFeedback in) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(svc.give(token, in)); }
}
