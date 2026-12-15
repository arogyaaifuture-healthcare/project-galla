package app.galla.customers;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Once a day, removes loyalty points that have passed their expiry date. Turn off with GALLA_JOBS_ENABLED=false. */
@Component @ConditionalOnProperty(name = "galla.jobs.enabled", havingValue = "true", matchIfMissing = true)
class LoyaltyExpiryJob {
  private static final Logger log = LoggerFactory.getLogger(LoyaltyExpiryJob.class);
  private final LoyaltyExpiry expiry;
  LoyaltyExpiryJob(LoyaltyExpiry expiry) { this.expiry = expiry; }
  @Scheduled(cron = "0 30 3 * * *", zone = "Asia/Kolkata") void run() { try { log.info("Expired loyalty points for {} customers", expiry.expireAll()); } catch (RuntimeException e) { log.error("Loyalty expiry failed", e); } }
}
