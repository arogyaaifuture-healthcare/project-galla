package app.galla.kitchen;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface KitchenRepository {
  boolean outletExists(UUID tenant, UUID outlet);
  /** One row per active item on a sent KOT whose order is still open or billed (not yet paid or cancelled). Oldest KOT first. */
  record Row(UUID kotId, int kotNo, Instant sentAt, UUID stationId, String stationName, int warnMinutes, int lateMinutes, UUID orderId, int orderNo, String orderType, String tableName,
             UUID itemId, String itemName, String quantity, String notes) {}
  List<Row> activeRows(UUID tenant, UUID outlet);
  /** Modifier names by order item id. */
  java.util.Map<UUID, List<String>> modifiers(UUID tenant, java.util.Collection<UUID> itemIds);
}
