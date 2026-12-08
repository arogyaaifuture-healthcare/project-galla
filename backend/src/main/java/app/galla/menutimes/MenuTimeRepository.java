package app.galla.menutimes;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Port for menu times. */
public interface MenuTimeRepository {
  record Window(UUID id, String name, Set<Integer> weekdays, LocalTime start, LocalTime end, Set<UUID> categoryIds, boolean active) {}
  record Stored(Window window, List<String> categoryNames) {}
  Optional<String> outletTimezone(UUID tenant, UUID outlet);
  Optional<UUID> windowOutlet(UUID tenant, UUID id);
  /** How many of these categories belong to the outlet. */
  int categoriesInOutlet(UUID tenant, UUID outlet, java.util.Collection<UUID> categories);
  boolean nameTaken(UUID tenant, UUID outlet, String name, UUID exceptId);
  List<Stored> windows(UUID tenant, UUID outlet);
  Optional<Stored> window(UUID tenant, UUID id);
  UUID insert(UUID tenant, UUID outlet, Window w);
  void update(UUID tenant, UUID id, Window w);
  void delete(UUID tenant, UUID id);
  /** Name of a category of the outlet. */
  Optional<String> categoryName(UUID tenant, UUID outlet, UUID category);
  void bumpMenuVersion(UUID tenant, UUID outlet);
}
