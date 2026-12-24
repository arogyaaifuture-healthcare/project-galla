package app.galla.help;

import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The home page's review section. Public and read-only: only reviews the restaurant allowed and platform staff approved. */
@RestController @RequestMapping("/api/v1/public")
public class PublicReviewsController {
  private final HelpService help;
  public PublicReviewsController(HelpService help) { this.help = help; }

  @GetMapping("/reviews")
  ResponseEntity<List<HelpRepository.PublicReview>> reviews() {
    return ResponseEntity.ok().cacheControl(CacheControl.maxAge(java.time.Duration.ofMinutes(5)).cachePublic()).body(help.publicReviews());
  }
}
