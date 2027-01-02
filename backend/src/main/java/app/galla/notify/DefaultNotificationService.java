package app.galla.notify;
import app.galla.user.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
class DefaultNotificationService implements NotificationService {
  static final int MAX_ATTEMPTS = 5;
  private static final Logger log = LoggerFactory.getLogger(DefaultNotificationService.class);
  private final OutboxRepository outbox; private final UserRepository users; private final EmailSender sender; private final Clock clock; private final String url;
  private final app.galla.platform.PlatformUserRepository platformUsers;
  DefaultNotificationService(OutboxRepository outbox, UserRepository users, EmailSender sender, Clock clock, @Value("${galla.public-url}") String url, app.galla.platform.PlatformUserRepository platformUsers) { this.outbox = outbox; this.users = users; this.sender = sender; this.clock = clock; this.url = url; this.platformUsers = platformUsers; }

  @Override public int emailPlatformAdmins(UUID tenantId, String template, Map<String, String> vars, String dedupeBase) {
    var all = new HashMap<>(vars); all.putIfAbsent("restaurant", outbox.tenantName(tenantId)); all.putIfAbsent("url", url);
    int n = 0;
    for (var admin : platformUsers.list())
      if ("SUPER_ADMIN".equals(admin.role()) && "ACTIVE".equals(admin.status()) && outbox.enqueueEmail(tenantId, admin.email(), template, all, dedupeBase + ":" + admin.email().toLowerCase())) n++;
    return n;
  }

  @Override public int emailOwners(UUID tenantId, String template, Map<String, String> vars, String dedupeBase) {
    var all = new HashMap<>(vars); all.putIfAbsent("restaurant", outbox.tenantName(tenantId)); all.putIfAbsent("url", url);
    int n = 0;
    for (String to : users.activeOwnerEmails(tenantId)) if (outbox.enqueueEmail(tenantId, to, template, all, dedupeBase + ":" + to.toLowerCase())) n++;
    return n;
  }

  @Override public int emailAddresses(UUID tenantId, java.util.Collection<String> recipients, String template, Map<String, String> vars, String dedupeBase) {
    var all = new HashMap<>(vars); all.putIfAbsent("restaurant", outbox.tenantName(tenantId)); all.putIfAbsent("url", url);
    int n = 0;
    for (String to : new java.util.LinkedHashSet<>(recipients)) if (outbox.enqueueEmail(tenantId, to, template, all, dedupeBase + ":" + to.toLowerCase())) n++;
    return n;
  }

  @Override public java.util.List<OutboxRepository.LogRow> mailLog(int limit) { return outbox.recent(Math.max(1, Math.min(limit, 500))); }
  @Override public Map<String, Integer> mailCounts() { return outbox.statusCounts(); }
  @Override public boolean retryMail(UUID id) { return outbox.retryFailed(id); }

  @Override public int dispatchDue() {
    int sent = 0;
    for (var item : outbox.claimDueEmails(50)) {
      try {
        var r = EmailTemplates.render(item.templateCode(), item.payload());
        sender.sendRich(item.recipient(), r.subject(), r.body(), r.html());
        outbox.markSent(item.id()); sent++;
      } catch (RuntimeException e) {
        log.warn("Email {} to {} failed (attempt {}): {}", item.templateCode(), item.recipient(), item.attempts(), e.toString());
        if (item.attempts() >= MAX_ATTEMPTS) outbox.markFailed(item.id(), e.toString());
        else outbox.markRetry(item.id(), e.toString(), clock.instant().plus(Duration.ofMinutes(Math.min(60, 1L << item.attempts()))));
      }
    }
    return sent;
  }
}
