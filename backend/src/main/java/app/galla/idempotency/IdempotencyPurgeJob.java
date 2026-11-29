package app.galla.idempotency;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Drops idempotency records past their 24 h retention. */
@Component @ConditionalOnProperty(name = "galla.jobs.enabled", havingValue = "true", matchIfMissing = true)
class IdempotencyPurgeJob {
  private static final Logger log = LoggerFactory.getLogger(IdempotencyPurgeJob.class);
  private final IdempotencyStore store;
  IdempotencyPurgeJob(IdempotencyStore store) { this.store = store; }
  @Scheduled(cron = "0 30 * * * *") void purge() { try { int n = store.purgeOlderThanHours(24); if (n > 0) log.info("Purged {} idempotency records", n); } catch (RuntimeException e) { log.error("Idempotency purge failed", e); } }
}
