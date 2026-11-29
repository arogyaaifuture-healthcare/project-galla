package app.galla.notify;
import app.galla.subscription.SubscriptionPolicy;
import app.galla.subscription.SubscriptionPolicy.Effective;
import app.galla.subscription.SubscriptionPorts.SubscriptionRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import app.galla.subscription.SubscriptionModels;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Finds restaurants whose trial or plan needs a notice and queues one email per owner. Every notice has a dedupe key (restaurant + kind + end date), so running the job every hour never repeats one,
 *  while an extended trial or a renewed plan (new end date) correctly gets its own notice later. */
@Service
public class TrialReminderService {
  static final int WARN_DAYS = 3;
  /** Trial reminders go out at T-7, T-3 and T-1 days; T-0 is the TRIAL_ENDED notice once the trial has ended (plan 18.6). */
  static final int[] TRIAL_MILESTONES = {1, 3, 7};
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

  private int one(SubscriptionModels.RestaurantRow r, Instant now) {
    if (!"ACTIVE".equals(r.tenantStatus()) || r.status() == null) return 0;
    UUID tenant = r.tenantId(); String status = r.status();
    Instant trialEnd = r.trialEndsAt(), periodEnd = r.periodEnd();
    boolean cancelling = Boolean.TRUE.equals(r.cancelAtPeriodEnd());
    Effective e = SubscriptionPolicy.effective(status, trialEnd, periodEnd, r.graceDays(), cancelling, now);
    if ("TRIALING".equals(status) && trialEnd != null) {
      String date = DAY.format(trialEnd), key = "trial:" + tenant + ":" + trialEnd.toEpochMilli() / 86_400_000L;
      if (e == Effective.TRIALING) {
        Duration left = Duration.between(now, trialEnd);
        for (int k : TRIAL_MILESTONES) { // the most specific milestone reached; each has its own dedupe key so none repeats
          if (left.compareTo(Duration.ofDays(k)) <= 0) {
            long days = Math.max(1, (left.toHours() + 23) / 24);
            return notifications.emailOwners(tenant, "TRIAL_ENDING", Map.of("days", String.valueOf(days), "date", date), key + ":ending:" + k);
          }
        }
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
