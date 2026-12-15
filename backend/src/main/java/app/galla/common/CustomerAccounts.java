package app.galla.common;

import java.math.BigDecimal;
import java.util.UUID;

/** What billing needs from the customer module for "put on account" and "pay with points" payments. */
public interface CustomerAccounts {
  /** Checks the payment is allowed (credit limit, points balance, redeem rules). Returns the points to take for LOYALTY, otherwise null. Locks the customer. */
  Integer validate(UUID tenant, UUID bill, UUID customer, String method, BigDecimal amount, BigDecimal billGrandTotal);
  /** Records the ledger entry once the payment row exists. */
  void post(UUID tenant, UUID user, UUID bill, UUID payment, UUID customer, String method, BigDecimal amount, Integer points, UUID shift);
}
