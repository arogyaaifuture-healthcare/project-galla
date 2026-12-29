package app.galla.inventory;

import app.galla.inventory.ExpiryDtos.Lot;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Storage port for stock batches with an expiry date. */
interface ExpiryRepository {
  /** Saves a batch; returns its id, or null when the stock item is not in this restaurant. */
  UUID add(UUID tenant, UUID outlet, UUID item, BigDecimal quantity, LocalDate expiresOn, String note, UUID user);
  /** Open batches, soonest first, with days left counted from today in the outlet's time zone. */
  List<Lot> open(UUID tenant, UUID outlet);
  /** Marks an open batch used or thrown; false when there is no such open batch. */
  boolean close(UUID tenant, UUID id, String outcome);
  boolean outletExists(UUID tenant, UUID outlet);
}
