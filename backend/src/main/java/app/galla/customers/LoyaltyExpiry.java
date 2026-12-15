package app.galla.customers;

import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Points are spent oldest first, so what has expired is what was earned past its date and not yet used or expired. */
@Service
class LoyaltyExpiry {
  private final CustomerRepository repo; private final Clock clock;
  LoyaltyExpiry(CustomerRepository repo, Clock clock) { this.repo = repo; this.clock = clock; }

  int expireAll() { int n = 0; for (var c : repo.customersWithExpiredPoints(clock.instant())) if (expireOne(c)) n++; return n; }

  @Transactional boolean expireOne(UUID customer) {
    var tenant = repo.tenantOf(customer);
    var f = repo.expiryFigures(customer, clock.instant());
    int pending = Math.min(Math.max(0, f[0] - f[1] - f[2]), Math.max(0, f[3]));
    if (pending <= 0) return false;
    repo.pointsEntry(tenant, customer, null, "EXPIRE", -pending, null, null, null, "Points expired", null);
    return true;
  }
}
