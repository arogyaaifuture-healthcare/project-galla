package app.galla.subscription;
import app.galla.subscription.SubscriptionModels.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Storage ports for the subscription module (implemented with JDBC; swappable and mockable). */
public final class SubscriptionPorts {
  private SubscriptionPorts() {}

  public interface PlanRepository {
    Optional<Plan> findDefaultActive();
    Optional<Plan> findById(UUID id);
    List<Plan> allPlans();
    List<Plan> activePlans();
    Plan create(String code, String name, BigDecimal monthly, BigDecimal quarterly, BigDecimal yearly, int trialDays, int maxUsers, int maxOutlets, java.util.Map<String, Integer> roleLimits, java.util.Map<String, Boolean> features);
    /** True when any restaurant is on this plan, or has it queued as its next plan. */
    boolean inUse(UUID id);
    /** Removes the plan row; false when it no longer exists. */
    boolean delete(UUID id);
    Optional<Plan> update(UUID id, String name, BigDecimal monthly, BigDecimal quarterly, BigDecimal yearly, Integer trialDays, Integer maxUsers, Integer maxOutlets, Boolean active, java.util.Map<String, Integer> roleLimits, java.util.Map<String, Boolean> features);
  }
  public interface SubscriptionRepository {
    /** A null trial end creates the subscription locked (SUSPENDED) until the first payment. */
    void create(UUID tenantId, Plan plan, Instant trialEndsAt, int graceDays);
    Optional<Sub> findByTenant(UUID tenantId, boolean lock);
    void activate(UUID id, String cycle, BigDecimal price, Instant anchor, int periodNumber, Instant start, Instant end);
    List<SubscriptionModels.RestaurantRow> overviewPage(int limit, int offset);
    /** Moves the end of a (still TRIALING) trial; returns false when the subscription is not in trial. */
    boolean setTrialEnd(UUID id, Instant newEnd);
    /** The plan the restaurant asked to move to; used from the next invoice on. Null clears it. */
    void setPendingPlan(UUID id, UUID planIdOrNull);
    void applyPendingPlan(UUID id);
    int outletCount(UUID tenantId);
    void setCancelAtPeriodEnd(UUID id, boolean cancel);
    /** Platform switch for a whole restaurant: ACTIVE or SUSPENDED. */
    boolean setTenantStatus(UUID tenantId, String status);
    /** Estimated monthly recurring revenue per currency: paid, in-period subscriptions of active restaurants (yearly price / 12). */
    Map<String, BigDecimal> mrrByCurrency(Instant now);
    void setGraceDays(UUID id, int days);
    /** Ends the subscription for good (super admin). */
    void markCancelled(UUID id);
    /** Brings a cancelled subscription back; it is then billed like any lapsed one. */
    void restart(UUID id);
  }
  public interface InvoiceRepository {
    Invoice create(Sub sub, String planName, String cycle, Instant start, Instant end, BigDecimal amount, String taxLabel, BigDecimal taxPercent, BigDecimal taxAmount, Instant dueAt);
    Optional<Invoice> findOpen(UUID tenantId);
    Optional<Invoice> findInvoice(UUID invoiceId, boolean lock);
    List<Invoice> listByTenant(UUID tenantId);
    java.math.BigDecimal paidTotalSince(Instant since);
    void markPaid(UUID id);
    void voidInvoice(UUID id, String reason);
    void recordPayment(UUID tenantId, UUID invoiceId, String method, BigDecimal amount, String reference, Instant receivedAt, String notes, UUID platformUserId);
    /** Platform invoice list: optional status and tenant filters, newest first. */
    List<Map<String, Object>> listAll(String status, UUID tenantId, int limit);
  }
  public interface ClaimRepository {
    Claim create(UUID tenantId, UUID invoiceId, String utr, UUID claimedBy);
    Optional<Claim> findPending(UUID invoiceId);
    Optional<Claim> findClaim(UUID id, boolean lock);
    List<Map<String, Object>> list(String status);
    void review(UUID id, String status, UUID platformUserId, String note);
  }
  public interface PlatformSettings {
    String get(String key, String fallback);
    void put(String key, String value);
    Map<String, String> allSettings();
    /** Next number of a named platform counter (atomic). */
    int nextCounter(String name);
  }
}
