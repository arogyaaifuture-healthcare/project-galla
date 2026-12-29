package app.galla.inventory;

import app.galla.inventory.ExpiryDtos.*;
import java.util.UUID;

/** Stock batches with expiry dates. */
interface ExpiryService {
  ExpiryView list(UUID tenant, UUID outlet);
  Lot add(UUID tenant, UUID user, LotIn in);
  /** Outcome is USED or THROWN. */
  void close(UUID tenant, UUID user, UUID id, String outcome);
}
