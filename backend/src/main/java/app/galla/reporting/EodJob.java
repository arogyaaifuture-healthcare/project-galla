package app.galla.reporting;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Every 5 minutes: restaurants that asked for an end-of-day email get a provisional summary if the day is still open at their set time. Repeats are harmless: each day is queued once. */
@Component @ConditionalOnProperty(name = "galla.jobs.enabled", havingValue = "true", matchIfMissing = true)
class EodJob {
  private static final Logger log = LoggerFactory.getLogger(EodJob.class);
  private final DayCloseService days;
  EodJob(DayCloseService days) { this.days = days; }
  @Scheduled(fixedDelayString = "PT5M", initialDelayString = "PT1M") void run() {
    try { int n = days.sendProvisional(); if (n > 0) log.info("Queued {} provisional day summaries", n); } catch (RuntimeException e) { log.error("Provisional day summary job failed", e); }
  }
}
