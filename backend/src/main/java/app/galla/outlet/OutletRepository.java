package app.galla.outlet;
import app.galla.outlet.OutletSettings.*;
import java.util.Optional;
import java.util.UUID;
public interface OutletRepository {
  /** Adds an active outlet that copies country, timezone, currency and tax basics from the tenant's oldest outlet. Returns its id. */
  UUID create(UUID tenantId, String name, String city, String phone);
  Optional<View> find(UUID tenantId, UUID id);
  /** Optimistic update: empty if the id is unknown or the version is stale. */
  Optional<View> update(UUID tenantId, UUID id, Patch p);
}
