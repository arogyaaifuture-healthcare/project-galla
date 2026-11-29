package app.galla.subscription;

import app.galla.common.ApiException;
import app.galla.subscription.SubscriptionPorts.PlanRepository;
import app.galla.subscription.SubscriptionPorts.SubscriptionRepository;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
class DefaultFeatureGate implements FeatureGate {
  private final SubscriptionRepository subs; private final PlanRepository plans;
  DefaultFeatureGate(SubscriptionRepository subs, PlanRepository plans) { this.subs = subs; this.plans = plans; }
  @Override public boolean has(UUID tenantId, String feature) {
    return subs.findByTenant(tenantId, false).flatMap(s -> plans.findById(s.planId())).map(p -> Boolean.TRUE.equals(p.features().get(feature))).orElse(false);
  }
  @Override public void require(UUID tenantId, String feature) {
    if (!has(tenantId, feature)) throw new ApiException(HttpStatus.PAYMENT_REQUIRED, "FEATURE_NOT_IN_PLAN", "Your plan does not include this feature. Upgrade to use it.");
  }
}
