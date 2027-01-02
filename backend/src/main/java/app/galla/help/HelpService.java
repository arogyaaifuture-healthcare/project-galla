package app.galla.help;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.help.HelpRepository.Message;
import app.galla.help.HelpRepository.Ticket;
import app.galla.subscription.SubscriptionPorts.PlatformSettings;
import app.galla.subscription.SubscriptionPorts.SubscriptionRepository;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Restaurant side of feedback and support (plan 19.1). Internal notes never leave this module through a tenant call. */
@Service
public class HelpService {
  static final int TICKETS_PER_HOUR = 5;
  static final Set<String> CONTEXT_KEYS = Set.of("appVersion", "browser", "route", "outletId", "traceId");
  public record TicketDetail(Ticket ticket, List<Message> messages) {}
  public record Prompt(boolean show, String context) {}

  private final app.galla.notify.NotificationService notifications;
  private final HelpRepository help; private final SubscriptionRepository subs; private final PlatformSettings counters; private final AuditLog audit; private final Clock clock;
  HelpService(HelpRepository help, SubscriptionRepository subs, PlatformSettings counters, AuditLog audit, Clock clock, app.galla.notify.NotificationService notifications) { this.notifications = notifications; this.help = help; this.subs = subs; this.counters = counters; this.audit = audit; this.clock = clock; }

  @Transactional public void sendFeedback(UUID tenantId, UUID userId, int rating, String category, String message, String context, boolean showPublicly) {
    String ctx = context == null || context.isBlank() ? "MANUAL" : context;
    help.addFeedback(tenantId, userId, rating, category, message == null || message.isBlank() ? null : message.trim(), ctx, showPublicly);
  }

  /** True once this restaurant has sent any feedback, so the daily reminder can stop. */
  @Transactional(readOnly = true) public boolean hasGivenFeedback(UUID tenantId) { return help.hasAnyFeedback(tenantId); }

  /** The daily reminder starts only once the restaurant has been using Galla for 3 days, and stops once it has given feedback. */
  @Transactional(readOnly = true) public boolean shouldAskDaily(UUID tenantId) {
    return !help.hasAnyFeedback(tenantId) && help.tenantCreatedBefore(tenantId, clock.instant().minus(Duration.ofDays(3)));
  }

  /** Reviews the restaurant allowed to be public and platform staff approved, newest first. */
  @Transactional(readOnly = true) public List<HelpRepository.PublicReview> publicReviews() { return help.approvedReviews(12); }

  /** Asks for feedback once when 10 or fewer trial days remain and once when the trial has ended; never twice for the same moment. The 3-day "Not now" snooze is kept by the browser. */
  @Transactional(readOnly = true) public Prompt prompt(UUID tenantId) {
    var s = subs.findByTenant(tenantId, false);
    if (s.isEmpty() || !"TRIALING".equals(s.get().status()) || s.get().trialEndsAt() == null) return new Prompt(false, null);
    var left = Duration.between(clock.instant(), s.get().trialEndsAt());
    String ctx = left.isNegative() ? "TRIAL_ENDED" : left.compareTo(Duration.ofDays(10)) <= 0 ? "TRIAL_ENDING" : null;
    if (ctx == null || help.hasFeedbackContext(tenantId, ctx)) return new Prompt(false, null);
    return new Prompt(true, ctx);
  }

  @Transactional public Ticket raise(UUID tenantId, UUID userId, String subject, String category, String priority, String description, Map<String, String> context) {
    if (help.ticketsCreatedSince(tenantId, clock.instant().minus(Duration.ofHours(1))) >= TICKETS_PER_HOUR)
      throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "You can raise " + TICKETS_PER_HOUR + " tickets an hour. Please wait a little or add to an existing ticket.");
    var clean = new LinkedHashMap<String, String>();
    if (context != null) context.forEach((k, v) -> { if (CONTEXT_KEYS.contains(k) && v != null) clean.put(k, v.length() > 200 ? v.substring(0, 200) : v); });
    String number = "GL-TKT-" + String.format("%06d", counters.nextCounter("ticket"));
    var t = help.createTicket(tenantId, userId, number, subject.trim(), category, priority, description.trim(), clean);
    audit.record(AuditEvent.tenantUser(tenantId, userId, "TICKET_CREATED", "support_ticket", t.id(), Map.of("number", number)));
    notifications.emailPlatformAdmins(tenantId, "TICKET_ADMIN_ALERT", Map.of("event", "new", "number", number, "subject", t.subject(), "priority", String.valueOf(priority), "category", String.valueOf(category)), "ticket-new:" + t.id());
    return t;
  }

  @Transactional(readOnly = true) public List<Ticket> mine(UUID tenantId, UUID userId, String role) {
    boolean all = "OWNER".equals(role) || "MANAGER".equals(role);
    return help.forTenant(tenantId, all ? null : userId);
  }

  @Transactional(readOnly = true) public TicketDetail detail(UUID tenantId, UUID userId, String role, UUID id) {
    Ticket t = visible(tenantId, userId, role, id);
    return new TicketDetail(t, help.messages(id, false));
  }

  /** A reply to a ticket that was waiting on the restaurant or already resolved reopens it. */
  @Transactional public void reply(UUID tenantId, UUID userId, String role, UUID id, String body) {
    Ticket t = visible(tenantId, userId, role, id);
    if ("CLOSED".equals(t.status())) throw ApiException.conflict("TICKET_CLOSED", "This ticket is closed. Raise a new one if you still need help.");
    help.addMessage(id, tenantId, "TENANT_USER", userId, body.trim(), false);
    if ("WAITING_CUSTOMER".equals(t.status()) || "RESOLVED".equals(t.status())) help.setStatus(id, "OPEN");
    notifications.emailPlatformAdmins(tenantId, "TICKET_ADMIN_ALERT", Map.of("event", "reply", "number", t.number(), "subject", t.subject(), "priority", String.valueOf(t.priority()), "category", String.valueOf(t.category())), "ticket-reply:" + id + ":" + clock.millis());
  }

  @Transactional public void close(UUID tenantId, UUID userId, String role, UUID id) {
    Ticket t = visible(tenantId, userId, role, id);
    if ("CLOSED".equals(t.status())) return;
    help.setStatus(id, "CLOSED");
    audit.record(AuditEvent.tenantUser(tenantId, userId, "TICKET_CLOSED", "support_ticket", id, Map.of("number", t.number())));
  }

  private Ticket visible(UUID tenantId, UUID userId, String role, UUID id) {
    Ticket t = help.find(id).filter(x -> x.tenantId().equals(tenantId)).orElseThrow(() -> ApiException.notFound("Ticket"));
    boolean all = "OWNER".equals(role) || "MANAGER".equals(role);
    if (!all && !t.createdBy().equals(userId)) throw ApiException.notFound("Ticket");
    return t;
  }
}
