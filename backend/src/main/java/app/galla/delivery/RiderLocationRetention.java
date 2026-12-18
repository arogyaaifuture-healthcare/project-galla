package app.galla.delivery;

import java.time.Clock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Rider location points are kept for 30 days, then deleted. Turn off with GALLA_JOBS_ENABLED=false. */
@Component @ConditionalOnProperty(name = "galla.jobs.enabled", havingValue = "true", matchIfMissing = true)
class RiderLocationRetention {
  private static final Logger log = LoggerFactory.getLogger(RiderLocationRetention.class);
  private final DeliveryRepository repo; private final Clock clock;
  RiderLocationRetention(DeliveryRepository repo, Clock clock) { this.repo = repo; this.clock = clock; }
  @Scheduled(cron = "0 15 3 * * *", zone = "Asia/Kolkata") void run() {
    try { log.info("Deleted {} old rider location points", repo.deleteLocationsBefore(clock.instant().minus(Duration.ofDays(30)))); } catch (RuntimeException e) { log.error("Rider location clean-up failed", e); }
  }
}
