package app.galla.offline;
import app.galla.offline.BillingPackDtos.TaxPart;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Port: the settings and taxes a terminal needs for offline billing. */
public interface BillingPackRepository {
  record OutletSettings(String timezone, int dayStartHour, int fiscalYearStartMonth, boolean pricesIncludeTax, String roundOffMode, BigDecimal serviceChargePercent, UUID serviceTaxProfileId, BigDecimal cashierDiscountLimitPercent, boolean shiftsRequired, int offlineMaxHours) {}
  Optional<OutletSettings> settings(UUID tenant, UUID outlet);
  List<TaxPart> profileParts(UUID tenant, UUID profile);
  /** Tax parts of each active menu item of the outlet that has a tax profile, in a stable order. */
  Map<UUID, List<TaxPart>> itemParts(UUID tenant, UUID outlet);

  /** The outlet's active UPI accounts that can make a QR (a UPI ID is set). */
  List<BillingPackDtos.PackAccount> paymentAccounts(UUID tenant, UUID outlet);

  /** The parts of a subscription that decide until when a counter may keep selling. */
  record SubscriptionTimes(String status, java.time.Instant trialEndsAt, java.time.Instant periodEnd, int graceDays, boolean cancelAtPeriodEnd) {
    /** The moment selling stops (end of the grace period), or null when that is not known. At or before {@code now} it has already stopped. */
    public static java.time.Instant endsAccess(SubscriptionTimes s, java.time.Instant now) {
      var e = app.galla.subscription.SubscriptionPolicy.effective(s.status(), s.trialEndsAt(), s.periodEnd(), s.graceDays(), s.cancelAtPeriodEnd(), now);
      if (!e.fullAccess()) return now;
      boolean trial = "TRIALING".equals(s.status()); var end = trial ? s.trialEndsAt() : s.periodEnd();
      return end == null ? null : s.cancelAtPeriodEnd() && !trial ? end : end.plus(java.time.Duration.ofDays(s.graceDays()));
    }
  }
  Optional<SubscriptionTimes> subscription(UUID tenant);
}
