package app.galla.feedback;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.feedback.FeedbackDtos.*;
import app.galla.whatsapp.ShareService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
class DefaultFeedbackService implements FeedbackService {
  static final int HAPPY = 4;
  private final FeedbackRepository repo; private final ShareService shares; private final AuditLog audit; private final Clock clock;
  DefaultFeedbackService(FeedbackRepository repo, ShareService shares, AuditLog audit, Clock clock) { this.repo = repo; this.shares = shares; this.audit = audit; this.clock = clock; }

  /** Only a Google address is accepted, so a review button can never send a customer somewhere else. */
  static String cleanUrl(String raw) {
    if (raw == null || raw.isBlank()) return null;
    String s = raw.trim(); URI u;
    try { u = new URI(s); } catch (java.net.URISyntaxException e) { throw bad("Enter the full Google review link, starting with https://"); }
    String host = u.getHost() == null ? "" : u.getHost().toLowerCase();
    boolean google = host.equals("g.page") || host.equals("g.co") || host.equals("goo.gl") || host.endsWith(".goo.gl") || host.equals("google.com") || host.endsWith(".google.com") || host.endsWith(".google.co.in") || host.equals("google.co.in");
    if (!"https".equalsIgnoreCase(u.getScheme()) || !google || u.getUserInfo() != null) throw bad("Use the Google review link of your business. It starts with https:// and is a Google address (for example g.page or google.com).");
    return s;
  }
  private static ApiException bad(String m) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "REVIEW_LINK_INVALID", m); }

  private PublicFeedback view(app.galla.whatsapp.WhatsappDtos.BillTarget t, Integer rating) {
    String url = rating != null && rating >= HAPPY ? repo.reviewUrl(t.tenantId(), t.outletId()).orElse(null) : null;
    return new PublicFeedback(rating != null, rating, url);
  }
  @Override @Transactional(readOnly = true) public PublicFeedback forCustomer(String token) {
    var t = shares.target(token); return view(t, repo.ratingOfBill(t.billId()).orElse(null));
  }
  @Override @Transactional public PublicFeedback give(String token, GiveFeedback in) {
    var t = shares.target(token);
    if ("VOID".equals(t.billStatus())) throw new ApiException(HttpStatus.CONFLICT, "BILL_VOID", "This bill was cancelled, so it cannot be rated.");
    if (!repo.insert(t.tenantId(), t.outletId(), t.billId(), in.rating(), in.comment())) throw ApiException.conflict("FEEDBACK_ALREADY_GIVEN", "You have already shared your feedback. Thank you!");
    return view(t, in.rating());
  }
  @Override @Transactional(readOnly = true) public FeedbackReport report(UUID t, UUID o, int days) {
    if (!repo.outletBelongsToTenant(t, o)) throw ApiException.notFound("Outlet");
    var since = clock.instant().minus(Duration.ofDays(Math.max(1, Math.min(365, days))));
    var stars = repo.starCounts(t, o, since); int n = stars.stream().mapToInt(Integer::intValue).sum();
    int sum = 0; for (int i = 0; i < 5; i++) sum += stars.get(i) * (i + 1);
    String avg = n == 0 ? "0.0" : BigDecimal.valueOf(sum).divide(BigDecimal.valueOf(n), 1, RoundingMode.HALF_UP).toPlainString();
    return new FeedbackReport(n, avg, stars, repo.recent(t, o, since, 100), repo.reviewUrl(t, o).orElse(null));
  }
  @Override @Transactional public ReviewLink setReviewLink(UUID t, UUID user, UUID o, String url) {
    if (!repo.outletBelongsToTenant(t, o)) throw ApiException.notFound("Outlet");
    String clean = cleanUrl(url); repo.setReviewUrl(t, o, clean);
    audit.record(AuditEvent.tenantUser(t, user, "REVIEW_LINK_SET", "outlet", o, Map.of("set", String.valueOf(clean != null))));
    return new ReviewLink(clean);
  }
}
