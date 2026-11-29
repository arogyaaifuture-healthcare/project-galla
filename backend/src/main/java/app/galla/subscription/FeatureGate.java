package app.galla.subscription;

import java.util.Set;
import java.util.UUID;

/** Plan feature flags (plan 18.3): what a restaurant's plan switches on. Off or unknown means off. */
public interface FeatureGate {
  /** The flags a plan may carry. */
  Set<String> KNOWN = Set.of("inventory", "delivery", "ai_summary", "whatsapp_bills", "exports", "online_orders", "gateway_payments", "data_requests");
  boolean has(UUID tenantId, String feature);
  /** Throws 402 FEATURE_NOT_IN_PLAN when the plan does not include the feature. */
  void require(UUID tenantId, String feature);
}
