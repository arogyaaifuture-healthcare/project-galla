package app.galla.menutimes;
import app.galla.menutimes.MenuTimeDtos.*;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public interface MenuTimeService {
  List<MenuTimeView> windows(UUID tenant, UUID outlet);
  MenuTimeView create(UUID tenant, UUID user, UUID outlet, MenuTimeBody in);
  MenuTimeView replace(UUID tenant, UUID user, UUID id, MenuTimeBody in);
  void delete(UUID tenant, UUID user, UUID id);
  /** For each category that belongs to an active window: is it served right now, and when. Categories served all day are not in the map. */
  Map<UUID, CategoryTiming> timings(UUID tenant, UUID outlet);
  /** The reason an order line for this category cannot be added right now, or empty when it can. */
  Optional<String> refusal(UUID tenant, UUID outlet, UUID categoryId);
}
