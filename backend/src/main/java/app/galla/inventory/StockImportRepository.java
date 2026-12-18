package app.galla.inventory;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Lookups the stock CSV import needs. Names are compared in lower case. */
public interface StockImportRepository {
  Map<String, UUID> stockItemsByName(UUID tenant);
  /** Active menu items of one outlet; a name used in two categories lists both ids. */
  Map<String, List<UUID>> menuItemsByName(UUID tenant, UUID outlet);
}
