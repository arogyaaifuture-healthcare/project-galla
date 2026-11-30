package app.galla.billing;
import java.util.UUID;
/** recomputeOrderStatus (plan 5.1): runs inside the same transaction after any bill or payment change. */
final class OrderStatus {
  private OrderStatus() {}
  static void recompute(BillingRepository repo, UUID tenant, UUID order) {
    var current = repo.orderStatus(tenant, order).orElse("CANCELLED");
    if ("CANCELLED".equals(current)) return;
    int active = repo.activeItemCount(tenant, order);
    String next;
    if (active == 0) next = "OPEN";
    else if (repo.billedActiveItemCount(tenant, order) == active) next = repo.unpaidBillCount(tenant, order) == 0 ? "PAID" : "BILLED";
    else next = "OPEN";
    if (!next.equals(current)) repo.setOrderStatus(tenant, order, next);
  }
}
