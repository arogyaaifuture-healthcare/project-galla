package app.galla.subscription;
import java.util.UUID;
/** The one place that knows what the restaurant's plan allows (plan 18.3). */
public interface PlanLimits {
  /** Throws 409 PLAN_LIMIT_USERS or PLAN_LIMIT_ROLE if one more active user with this role would not fit. */
  void checkCanAddUser(UUID tenantId, String role);
  /** Throws 409 PLAN_TOO_SMALL if what the restaurant already has would not fit the other plan. */
  void checkCanSwitchTo(UUID tenantId, app.galla.subscription.SubscriptionModels.Plan target);
  /** Throws 409 PLAN_LIMIT_OUTLETS if one more active outlet would not fit the plan. */
  void checkCanAddOutlet(UUID tenantId);
  /** Only the per-role cap (used when an active user changes role: the total does not change). */
  void checkRoleCap(UUID tenantId, String role);
}
