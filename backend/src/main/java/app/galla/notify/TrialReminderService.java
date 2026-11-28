package app.galla.notify;
import app.galla.subscription.SubscriptionPolicy;
import app.galla.subscription.SubscriptionPolicy.Effective;
import app.galla.subscription.SubscriptionPorts.SubscriptionRepository;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Finds restaurants whose trial or plan needs a notice and queues one email per owner. Every notice has a dedupe key (restaurant + kind + end date), so running the job every hour never repeats one,
 *  while an extended trial or a renewed plan (new end date) correctly gets its own notice later. */
@Service
public class TrialReminderService {
  static final int WARN_DAYS = 3;
  private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy").withZone(ZoneId.of("Asia/Kolkata"));
  private final SubscriptionRepository subs; private final NotificationService notifications; private final Clock clock;
  TrialReminderService(SubscriptionRepository subs, NotificationService notifications, Clock clock) { this.subs = subs; this.notifications = notifications; this.clock = clock; }

  /** Returns how many emails were queued. */
  public int run() {
    int queued = 0; Instant now = clock.instant();
    for (int offset = 0; ; offset += 200) {
      var page = subs.overviewPage(200, offset);
      for (var r : page) queued += one(r, now);
      if (page.size() < 200) break;
    }
    return queued;
  }

  private static Instant ts(Object o) { return o == null ? null : ((Timestamp) o).toInstant(); }
  private int one(Map<String, Object> r, Instant now) {
    if (!"ACTIVE".equals(r.get("tenantStatus")) || r.get("status") == null) return 0;
    UUID tenant = (UUID) r.get("tenantId"); String status = (String) r.get("status");
    Instant trialEnd = ts(r.get("trialEndsAt")), periodEnd = ts(r.get("periodEnd"));
    boolean cancelling = Boolean.TRUE.equals(r.get("cancelAtPeriodEnd"));
    Effective e = SubscriptionPolicy.effective(status, trialEnd, periodEnd, (Integer) r.get("graceDays"), cancelling, now);
    if ("TRIALING".equals(status) && trialEnd != null) {
      String date = DAY.format(trialEnd), key = "trial:" + tenant + ":" + trialEnd.toEpochMilli() / 86_400_000L;
      if (e == Effective.TRIALING && Duration.between(now, trialEnd).compareTo(Duration.ofDays(WARN_DAYS)) <= 0) {
        long days = Math.max(1, (Duration.between(now, trialEnd).toHours() + 23) / 24);
        return notifications.emailOwners(tenant, "TRIAL_ENDING", Map.of("days", String.valueOf(days), "date", date), key + ":ending");
      }
      if (!e.fullAccess() || e == Effective.PAST_DUE) return notifications.emailOwners(tenant, "TRIAL_ENDED", Map.of("date", date), key + ":ended");
    } else if ("ACTIVE".equals(status) && periodEnd != null) {
      String date = DAY.format(periodEnd), key = "plan:" + tenant + ":" + periodEnd.toEpochMilli() / 86_400_000L;
      if (e == Effective.ACTIVE && !cancelling && Duration.between(now, periodEnd).compareTo(Duration.ofDays(WARN_DAYS)) <= 0)
        return notifications.emailOwners(tenant, "RENEWAL_DUE", Map.of("date", date), key + ":renew");
      if (e == Effective.PAST_DUE || e == Effective.SUSPENDED || e == Effective.CANCELLED) return notifications.emailOwners(tenant, "PLAN_ENDED", Map.of("date", date), key + ":ended");
    }
    return 0;
  }
}
