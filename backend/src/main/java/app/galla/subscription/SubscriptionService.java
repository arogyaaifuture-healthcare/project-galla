package app.galla.subscription;
import app.galla.subscription.SubscriptionDtos.*;
import java.util.UUID;
/** Restaurant-side subscription use cases. */
public interface SubscriptionService {
  /** Called once when a restaurant registers: starts the free trial of the default plan. */
  void startTrial(UUID tenantId);
  /** Creates the subscription without a free trial: access stays locked until the first payment is confirmed. */
  void startWithoutTrial(UUID tenantId);
  SubscriptionView view(UUID tenantId);
  /** Creates (or returns the already open) invoice for the next period, with the UPI payment link. */
  InvoiceView requestInvoice(UUID tenantId, UUID userId, String cycle);
  /** The super admin issues the next invoice for a restaurant (audited as a platform action). */
  InvoiceView issueInvoiceForPlatform(UUID tenantId, UUID platformUserId, String cycle);
  java.util.List<InvoiceDetail> invoices(UUID tenantId);
  /** Stops renewal at the end of the paid period (access continues until then). */
  java.util.List<PlanOption> plans(UUID tenantId);
  /** The plans the home page may show: active ones that have at least one price set. Needs no sign-in. */
  java.util.List<PublicPlanView> publicPlans();
  /** Chooses the plan for the next invoice onwards. Choosing the current plan again undoes an earlier choice. */
  void changePlan(UUID tenantId, UUID userId, UUID planId);
  void cancel(UUID tenantId, UUID userId);
  void resume(UUID tenantId, UUID userId);
  ClaimView submitClaim(UUID tenantId, UUID userId, UUID invoiceId, String utr);
  /** What this restaurant may currently do; used by the access filter on every request. */
  Access access(UUID tenantId);
}
