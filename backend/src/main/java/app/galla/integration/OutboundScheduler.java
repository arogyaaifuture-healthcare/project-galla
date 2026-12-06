package app.galla.integration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs the outbound worker every few seconds. Turn off with GALLA_JOBS_ENABLED=false, like the other background jobs. */
@Component @ConditionalOnProperty(name = "galla.jobs.enabled", havingValue = "true", matchIfMissing = true)
class OutboundScheduler {
  private static final Logger LOG = LoggerFactory.getLogger(OutboundScheduler.class);
  private final OutboundService outbound;
  OutboundScheduler(OutboundService outbound) { this.outbound = outbound; }
  @Scheduled(fixedDelayString = "PT5S", initialDelayString = "PT20S") void run() { try { outbound.runDue(); } catch (RuntimeException e) { LOG.error("Outbound worker failed", e); } }
}
