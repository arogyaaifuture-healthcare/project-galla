package app.galla.help;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.help.HelpRepository.FeedbackRow;
import app.galla.help.HelpRepository.Ticket;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Platform side: inbox, replies, internal notes, assignment, feedback overview (plan 19.2). */
@Service
public class PlatformHelpService {
  static final Set<String> STATUSES = Set.of("OPEN", "IN_PROGRESS", "WAITING_CUSTOMER", "RESOLVED", "CLOSED");
  public record Detail(Ticket ticket, List<HelpRepository.Message> messages) {}
  public record FeedbackOverview(Double average30d, int count30d, Map<String, Integer> byCategory, List<FeedbackRow> recent) {}

  private final HelpRepository help; private final AuditLog audit; private final Clock clock;
  private final app.galla.notify.NotificationService notifications;
  PlatformHelpService(HelpRepository help, AuditLog audit, Clock clock, app.galla.notify.NotificationService notifications) { this.notifications = notifications; this.help = help; this.audit = audit; this.clock = clock; }

  @Transactional(readOnly = true) public List<Ticket> inbox(String status, String priority, UUID tenantId, UUID assignee) {
    return help.inbox(blank(status), blank(priority), tenantId, assignee, 200);
  }
  @Transactional(readOnly = true) public Detail detail(UUID id) {
    Ticket t = help.find(id).orElseThrow(() -> ApiException.notFound("Ticket"));
    return new Detail(t, help.messages(id, true));
  }
  /** A public reply the restaurant sees, or an internal note only platform staff see. A public reply moves the ticket to WAITING_CUSTOMER unless a status is given. */
  @Transactional public void reply(UUID adminId, UUID id, String body, boolean internal, String status) {
    Ticket t = help.find(id).orElseThrow(() -> ApiException.notFound("Ticket"));
    if (status != null && !STATUSES.contains(status)) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "Unknown status");
    help.addMessage(id, t.tenantId(), "PLATFORM_USER", adminId, body.trim(), internal);
    if (status != null) help.setStatus(id, status);
    else if (!internal && ("OPEN".equals(t.status()) || "IN_PROGRESS".equals(t.status()))) help.setStatus(id, "WAITING_CUSTOMER");
    audit.record(AuditEvent.platformUser(t.tenantId(), adminId, internal ? "TICKET_NOTE_ADDED" : "TICKET_REPLIED", "support_ticket", id, Map.of("number", t.number()), null));
    if (!internal) notifications.emailOwners(t.tenantId(), "TICKET_REPLIED", Map.of("number", t.number(), "subject", t.subject()), "ticket-replied:" + id + ":" + clock.millis());
  }
  @Transactional public void setStatus(UUID adminId, UUID id, String status) {
    if (!STATUSES.contains(status)) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "Unknown status");
    Ticket t = help.find(id).orElseThrow(() -> ApiException.notFound("Ticket"));
    help.setStatus(id, status);
    audit.record(AuditEvent.platformUser(t.tenantId(), adminId, "TICKET_STATUS_CHANGED", "support_ticket", id, Map.of("number", t.number(), "status", status), null));
  }
  /** Approve or hide a review that the restaurant allowed to be shown on the home page. */
  @Transactional public void approveReview(UUID adminId, UUID feedbackId, boolean approved) {
    UUID tenant = help.setReviewApproved(feedbackId, approved).orElseThrow(() -> ApiException.notFound("Public review"));
    audit.record(AuditEvent.platformUser(tenant, adminId, approved ? "REVIEW_APPROVED" : "REVIEW_HIDDEN", "feedback", feedbackId, Map.of(), null));
  }
  @Transactional public void assign(UUID adminId, UUID id, UUID assignee) {
    Ticket t = help.find(id).orElseThrow(() -> ApiException.notFound("Ticket"));
    help.assign(id, assignee);
    audit.record(AuditEvent.platformUser(t.tenantId(), adminId, "TICKET_ASSIGNED", "support_ticket", id, Map.of("number", t.number()), null));
  }
  @Transactional(readOnly = true) public FeedbackOverview feedback(UUID tenantId) {
    var since = clock.instant().minus(Duration.ofDays(30));
    var byCat = help.feedbackCountsByCategory(since);
    return new FeedbackOverview(help.averageRatingSince(since), byCat.values().stream().mapToInt(Integer::intValue).sum(), byCat, help.recentFeedback(tenantId, 50));
  }
  public double averageRating30d() { Double a = help.averageRatingSince(clock.instant().minus(Duration.ofDays(30))); return a == null ? 0 : Math.round(a * 10) / 10.0; }
  public int openTickets() { return help.openTicketCount(); }
  private static String blank(String s) { return s == null || s.isBlank() ? null : s; }
}
