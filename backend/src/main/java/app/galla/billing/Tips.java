package app.galla.billing;

import app.galla.common.ApiException;
import app.galla.common.Money;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/** A tip is money from the guest to staff, on top of the bill: never part of the bill total, never taxed, and kept with the payment that carried it. */
record Tips(BigDecimal amount, UUID staff) {
  static final Tips NONE = new Tips(Money.ZERO, null);

  /** @param text amount as typed, null or blank for no tip. 422 when the outlet has tips switched off or the staff member is not a working user of this restaurant. */
  static Tips check(BillingRepository repo, UUID tenant, UUID outlet, String text, UUID staff) {
    if (text == null || text.isBlank()) {
      if (staff != null) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "TIP_STAFF_INVALID", "Choose a staff member only when there is a tip");
      return NONE;
    }
    var amount = Money.round(new BigDecimal(text));
    if (amount.signum() < 0) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "TIP_INVALID", "A tip cannot be negative");
    if (amount.signum() == 0) return NONE;
    var settings = repo.settings(tenant, outlet).orElseThrow(() -> ApiException.notFound("Outlet"));
    if (!settings.tipsEnabled()) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "TIPS_DISABLED", "Tips are switched off for this outlet");
    if (staff != null && !repo.activeUser(tenant, staff)) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "TIP_STAFF_INVALID", "That staff member is not available. Choose someone else.");
    return new Tips(amount, staff);
  }
}
