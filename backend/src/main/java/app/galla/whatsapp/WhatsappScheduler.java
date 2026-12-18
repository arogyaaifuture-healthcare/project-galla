package app.galla.whatsapp;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Sends queued WhatsApp bills. Does nothing while WhatsApp is not set up. Turn off with GALLA_JOBS_ENABLED=false. */
@Component @ConditionalOnProperty(name = "galla.jobs.enabled", havingValue = "true", matchIfMissing = true)
class WhatsappScheduler {
  private static final Logger log = LoggerFactory.getLogger(WhatsappScheduler.class);
  private final WhatsappSendService svc;
  WhatsappScheduler(WhatsappSendService svc) { this.svc = svc; }
  @Scheduled(fixedDelayString = "PT30S", initialDelayString = "PT45S") void dispatch() { try { svc.dispatchDue(); } catch (RuntimeException e) { log.error("WhatsApp dispatch failed", e); } }
}
