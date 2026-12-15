package app.galla.customers;

import app.galla.common.ApiException;
import app.galla.common.CustomerAccounts;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** The rules for "put it on the customer's account" and "pay with points". Runs inside the payment's transaction. */
@Service
class DefaultCustomerAccounts implements CustomerAccounts {
  private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
  private final CustomerRepository repo; private final Clock clock;
  DefaultCustomerAccounts(CustomerRepository repo, Clock clock) { this.repo = repo; this.clock = clock; }
  private static ApiException bad(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }

  /** Points that can be spent now: the balance less points already past their expiry date that the nightly job has not removed yet. */
  int available(UUID customer) {
    var f = repo.expiryFigures(customer, clock.instant());
    int pending = Math.max(0, f[0] - f[1] - f[2]);
    return Math.max(0, f[3] - pending);
  }

  @Override public Integer validate(UUID t, UUID bill, UUID customer, String method, BigDecimal amount, BigDecimal grandTotal) {
    var limit = repo.lockForCredit(t, customer).orElseThrow(() -> bad("CUSTOMER_NOT_FOUND", "This customer no longer exists"));
    if ("ON_ACCOUNT".equals(method)) {
      var after = repo.balance(customer).add(amount);
      if (after.compareTo(limit) > 0)
        throw bad("CREDIT_LIMIT_EXCEEDED", "This would take the customer to " + after.toPlainString() + ", above their credit limit of " + limit.toPlainString());
      return null;
    }
    var prog = repo.program(t).filter(CustomerDtos.LoyaltyView::enabled).orElseThrow(() -> bad("LOYALTY_OFF", "Loyalty points are not switched on"));
    var per = prog.rupeesPerPoint();
    var pts = amount.divide(per, 6, RoundingMode.HALF_UP);
    if (pts.stripTrailingZeros().scale() > 0) throw bad("POINTS_NOT_WHOLE", "Pay a multiple of " + per.toPlainString() + " rupees so whole points are used");
    int points = pts.intValueExact();
    if (points < prog.minRedeemPoints()) throw bad("BELOW_MIN_REDEEM", "At least " + prog.minRedeemPoints() + " points must be used at a time");
    var already = repo.billLoyaltyAmount(bill);
    var cap = grandTotal.multiply(prog.maxRedeemPercent()).divide(HUNDRED, 2, RoundingMode.DOWN);
    if (already.add(amount).compareTo(cap) > 0) throw bad("ABOVE_MAX_REDEEM", "Points can pay at most " + prog.maxRedeemPercent().stripTrailingZeros().toPlainString() + "% of a bill (" + cap.toPlainString() + ")");
    int have = available(customer);
    if (points > have) throw bad("NOT_ENOUGH_POINTS", "The customer has " + have + " points available");
    return points;
  }

  @Override public void post(UUID t, UUID user, UUID bill, UUID payment, UUID customer, String method, BigDecimal amount, Integer points, UUID shift) {
    var f = repo.bill(t, bill).orElseThrow(() -> ApiException.notFound("Bill"));
    if ("ON_ACCOUNT".equals(method)) repo.ledgerEntry(t, customer, f.outletId(), "CHARGE", amount, bill, payment, null, null, null, null, shift, f.businessDate(), user);
    else repo.pointsEntry(t, customer, f.outletId(), "REDEEM", -points, bill, null, null, null, user);
  }
}
