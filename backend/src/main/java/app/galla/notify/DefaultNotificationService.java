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
  DefaultNotificationService(OutboxRepository outbox, UserRepository users, EmailSender sender, Clock clock, @Value("${galla.public-url}") String url) { this.outbox = outbox; this.users = users; this.sender = sender; this.clock = clock; this.url = url; }

  @Override public int emailOwners(UUID tenantId, String template, Map<String, String> vars, String dedupeBase) {
    var all = new HashMap<>(vars); all.putIfAbsent("restaurant", outbox.tenantName(tenantId)); all.putIfAbsent("url", url);
    int n = 0;
    for (String to : users.activeOwnerEmails(tenantId)) if (outbox.enqueueEmail(tenantId, to, template, all, dedupeBase + ":" + to.toLowerCase())) n++;
    return n;
  }

  @Override public int dispatchDue() {
    int sent = 0;
    for (var item : outbox.claimDueEmails(50)) {
      try {
        var r = EmailTemplates.render(item.templateCode(), item.payload());
        sender.send(item.recipient(), r.subject(), r.body());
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
