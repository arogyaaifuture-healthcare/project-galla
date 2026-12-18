package app.galla.inventory;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Every 30 minutes: each outlet with something low gets one email per business day, after 8 in the morning. Repeats are harmless: a day is queued once. */
@Component @ConditionalOnProperty(name = "galla.jobs.enabled", havingValue = "true", matchIfMissing = true)
class LowStockJob {
  private static final Logger log = LoggerFactory.getLogger(LowStockJob.class);
  private final StockInsightsService svc;
  LowStockJob(StockInsightsService svc) { this.svc = svc; }
  @Scheduled(fixedDelayString = "PT30M", initialDelayString = "PT3M") void run() {
    try { int n = svc.sendDueLowStock(); if (n > 0) log.info("Queued {} low-stock emails", n); } catch (RuntimeException e) { log.error("Low-stock email job failed", e); }
  }
}
