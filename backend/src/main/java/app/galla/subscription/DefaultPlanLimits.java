package app.galla.subscription;
import app.galla.common.ApiException;
import app.galla.subscription.SubscriptionModels.Plan;
import app.galla.subscription.SubscriptionPorts.*;
import app.galla.user.UserRepository;
import java.util.UUID;
import org.springframework.stereotype.Service;
@Service
class DefaultPlanLimits implements PlanLimits {
  private final SubscriptionRepository subs; private final PlanRepository plans; private final UserRepository users;
  DefaultPlanLimits(SubscriptionRepository subs, PlanRepository plans, UserRepository users) { this.subs = subs; this.plans = plans; this.users = users; }
  private Plan plan(UUID tenantId) { return subs.findByTenant(tenantId, false).flatMap(x -> plans.findById(x.planId())).orElseThrow(() -> ApiException.notFound("Plan")); }
  @Override public void checkCanAddUser(UUID tenantId, String role) {
    var plan = plan(tenantId); int total = users.countActive(tenantId);
    if (total >= plan.maxUsers()) throw ApiException.conflict("PLAN_LIMIT_USERS", "Your plan allows " + plan.maxUsers() + " active users (you have " + total + "). Disable a user or ask for a bigger plan.");
    checkRoleCap(tenantId, role);
  }
  @Override public void checkCanSwitchTo(UUID tenantId, Plan target) {
    int total = users.countActive(tenantId);
    if (total > target.maxUsers()) throw ApiException.conflict("PLAN_TOO_SMALL", target.name() + " allows " + target.maxUsers() + " active users and you have " + total + ". Disable " + (total - target.maxUsers()) + " first.");
    for (var cap : target.roleLimits().entrySet()) {
      int n = users.countActiveWithRole(tenantId, cap.getKey());
      if (n > cap.getValue()) throw ApiException.conflict("PLAN_TOO_SMALL", target.name() + " allows " + cap.getValue() + " active " + cap.getKey().toLowerCase() + " users and you have " + n + ".");
    }
    int outlets = subs.outletCount(tenantId);
    if (outlets > target.maxOutlets()) throw ApiException.conflict("PLAN_TOO_SMALL", target.name() + " allows " + target.maxOutlets() + " outlets and you have " + outlets + ".");
  }
  @Override public void checkCanAddOutlet(UUID tenantId) {
    var plan = plan(tenantId); int n = subs.outletCount(tenantId);
    if (n >= plan.maxOutlets()) throw ApiException.conflict("PLAN_LIMIT_OUTLETS", "Your plan allows " + plan.maxOutlets() + " outlet" + (plan.maxOutlets() == 1 ? "" : "s") + " (you have " + n + "). Ask for a bigger plan to add another.");
  }
  @Override public void checkRoleCap(UUID tenantId, String role) {
    Integer cap = plan(tenantId).roleLimits().get(role);
    if (cap == null) return;
    int n = users.countActiveWithRole(tenantId, role);
    if (n >= cap) throw ApiException.conflict("PLAN_LIMIT_ROLE", "Your plan allows " + cap + " active " + role.toLowerCase() + " users (you have " + n + ").");
  }
}
