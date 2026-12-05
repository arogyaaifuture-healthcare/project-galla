package app.galla.starter;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

/** Port used to copy a ready-made menu into one outlet. Tenant-scoped. */
public interface StarterRepository {
  boolean outletBelongsToTenant(UUID tenant, UUID outlet);
  Optional<UUID> categoryByName(UUID tenant, UUID outlet, String name);
  UUID createCategory(UUID tenant, UUID outlet, String name, int sortOrder);
  boolean itemExists(UUID tenant, UUID outlet, UUID category, String name);
  UUID insertItem(UUID tenant, UUID outlet, UUID category, String name, String description, BigDecimal price, String foodType, int sortOrder);
  void insertVariant(UUID tenant, UUID item, String name, BigDecimal price, int sortOrder);
}
