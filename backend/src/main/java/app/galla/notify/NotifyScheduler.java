package app.galla.notify;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs the two background jobs. Turn off with GALLA_JOBS_ENABLED=false (for example on a server that should only answer requests). Several servers may run it at once: the outbox claims rows with SKIP LOCKED and notices are de-duplicated. */
@Component @ConditionalOnProperty(name = "galla.jobs.enabled", havingValue = "true", matchIfMissing = true)
class NotifyScheduler {
  private static final Logger log = LoggerFactory.getLogger(NotifyScheduler.class);
  private final NotificationService notifications; private final TrialReminderService reminders;
  NotifyScheduler(NotificationService n, TrialReminderService r) { this.notifications = n; this.reminders = r; }
  @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT30S") void dispatch() { try { notifications.dispatchDue(); } catch (RuntimeException e) { log.error("Email dispatch failed", e); } }
  @Scheduled(cron = "0 5 * * * *") void remind() { try { int n = reminders.run(); if (n > 0) log.info("Queued {} reminder emails", n); } catch (RuntimeException e) { log.error("Reminder job failed", e); } }
}
