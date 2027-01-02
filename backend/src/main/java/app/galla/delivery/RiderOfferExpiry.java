package app.galla.delivery;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Every few seconds: a rider offer nobody answered in time moves on to the next free rider. Turn off with GALLA_JOBS_ENABLED=false. */
@Component @ConditionalOnProperty(name = "galla.jobs.enabled", havingValue = "true", matchIfMissing = true)
class RiderOfferExpiry {
  private static final Logger log = LoggerFactory.getLogger(RiderOfferExpiry.class);
  private final DeliveryService svc;
  RiderOfferExpiry(DeliveryService svc) { this.svc = svc; }
  @Scheduled(fixedDelay = 5000, initialDelay = 20000) void run() {
    try {
      for (var o : svc.dueOffers(50)) {
        try { svc.expireOffer(o.tenantId(), o.deliveryId()); } catch (RuntimeException e) { log.warn("Could not move rider offer for delivery {} on: {}", o.deliveryId(), e.getMessage()); }
      }
    } catch (RuntimeException e) { log.error("Rider offer check failed", e); }
  }
}
