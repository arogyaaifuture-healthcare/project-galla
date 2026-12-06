package app.galla.integration;
import app.galla.integration.MappingDtos.MappingView;
import app.galla.integration.MappingDtos.NeededView;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Port for item mappings. Every method is scoped to the tenant. */
interface MappingRepository {
  /** The outlet of the account when it belongs to the tenant. */
  Optional<UUID> accountOutlet(UUID tenantId, UUID accountId);
  boolean menuItemExists(UUID tenantId, UUID outletId, UUID menuItemId);
  boolean variantBelongs(UUID tenantId, UUID menuItemId, UUID variantId);
  UUID upsert(UUID tenantId, UUID accountId, String itemId, String variantKey, String name, String status, UUID menuItemId, UUID variantId, UUID by);
  Optional<MappingView> find(UUID tenantId, UUID id);
  List<MappingView> list(UUID tenantId, UUID accountId);
  void delete(UUID tenantId, UUID id);
  List<NeededView> needed(UUID tenantId, UUID accountId);
}
