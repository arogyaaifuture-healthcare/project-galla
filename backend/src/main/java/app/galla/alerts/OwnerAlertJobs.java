package app.galla.alerts;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Background work for owner alerts. Each step is safe to repeat and safe on several servers (unique keys in the database). */
@Component @ConditionalOnProperty(name = "galla.jobs.enabled", havingValue = "true", matchIfMissing = true)
class OwnerAlertJobs {
  private static final Logger log = LoggerFactory.getLogger(OwnerAlertJobs.class);
  private final OwnerAlertsService svc;
  OwnerAlertJobs(OwnerAlertsService svc) { this.svc = svc; }
  @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT90S") void alerts() {
    try { int n = svc.runAlerts(); if (n > 0) log.info("Raised {} owner alerts", n); } catch (RuntimeException e) { log.error("Owner alert job failed", e); }
  }
  @Scheduled(fixedDelayString = "PT5M", initialDelayString = "PT2M") void digests() {
    try { int n = svc.runDigests(); if (n > 0) log.info("Raised {} owner summaries", n); } catch (RuntimeException e) { log.error("Owner summary job failed", e); }
  }
  @Scheduled(fixedDelayString = "PT30S", initialDelayString = "PT45S") void whatsapp() {
    try { svc.dispatchWhatsapp(); } catch (RuntimeException e) { log.error("Owner WhatsApp job failed", e); }
  }
}
