package app.galla.billing;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Every minute: a UPI QR nobody confirmed in time becomes EXPIRED (plan 8.2). Confirming checks the time too, so this only keeps the lists tidy. */
@Component @ConditionalOnProperty(name = "galla.jobs.enabled", havingValue = "true", matchIfMissing = true)
class UpiExpiryJob {
  private static final Logger log = LoggerFactory.getLogger(UpiExpiryJob.class);
  private final BillingRepository repo; private final Clock clock;
  UpiExpiryJob(BillingRepository repo, Clock clock) { this.repo = repo; this.clock = clock; }
  @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT45S") void run() {
    try { int n = repo.expirePending(clock.instant()); if (n > 0) log.info("Expired {} unconfirmed UPI payments", n); } catch (RuntimeException e) { log.error("UPI expiry job failed", e); }
  }
}
