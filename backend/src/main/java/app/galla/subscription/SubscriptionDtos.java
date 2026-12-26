package app.galla.subscription;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.UUID;
public final class SubscriptionDtos {
  private SubscriptionDtos() {}
  public record InvoiceView(UUID id, String number, String amount, String currency, String cycle, Instant periodStart, Instant periodEnd, String status, String upiUri) {}
  public record ClaimView(UUID id, String utr, String status, Instant createdAt, String reviewNote) {}
  public record SubscriptionView(String status, String planName, String cycle, Instant trialEndsAt, Instant periodEnd, long daysLeft, boolean pricingSet,
      String priceMonthly, String priceQuarterly, String priceYearly, String currency, String accessMode, boolean upiConfigured, InvoiceView openInvoice, ClaimView pendingClaim, boolean cancelAtPeriodEnd, String pendingPlanName, java.util.Map<String, Boolean> features, int maxUsers, int maxOutlets, java.util.Map<String, Integer> roleLimits, boolean renewalAvailable) {}
  /** A plan as the home page shows it. Prices are strings so no rounding happens in transit. */
  public record PublicPlanView(String name, String priceMonthly, String priceQuarterly, String priceYearly, int trialDays, int maxUsers, int maxOutlets) {}
  public record PlanOption(UUID id, String name, String priceMonthly, String priceQuarterly, String priceYearly, int maxUsers, int maxOutlets, boolean current, boolean pending) {}
  public record ChangePlanRequest(@jakarta.validation.constraints.NotNull UUID planId) {}
  public record InvoiceDetail(UUID id, String number, String planName, String cycle, Instant periodStart, Instant periodEnd, String amountBeforeTax, String taxLabel, String taxPercent, String taxAmount, String total, String currency, String status, Instant dueAt) {}
  public record InvoiceRequest(@NotNull @Pattern(regexp = "MONTHLY|QUARTERLY|YEARLY") String cycle) {}
  public record ClaimRequest(@NotBlank @Pattern(regexp = "^[A-Za-z0-9]{10,30}$", message = "Enter the 12-digit UTR / reference number from your UPI app") String utr) {}
  public record Access(boolean full, String effective, boolean readOnlyAllowed) {}
}
