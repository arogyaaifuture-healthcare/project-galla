package app.galla.kitchen;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface KitchenRepository {
  boolean outletExists(UUID tenant, UUID outlet);
  /** One row per active item on a sent KOT whose order is still open or billed (not yet paid or cancelled). Oldest KOT first. */
  record Row(UUID kotId, int kotNo, Instant sentAt, UUID stationId, String stationName, int warnMinutes, int lateMinutes, UUID orderId, int orderNo, String orderType, String tableName,
             UUID itemId, String itemName, String quantity, String notes, String kitchenStatus) {}
  /** An order line as the kitchen sees it. kotId is null until the line was sent to the kitchen. */
  record ItemRef(UUID id, UUID kotId, String status, String kitchenStatus) {}
  java.util.Optional<ItemRef> item(UUID tenant, UUID itemId);
  List<ItemRef> kotItems(UUID tenant, UUID kot);
  /** Moves one line from one kitchen state to another and keeps the timestamps right. False when the line is no longer in the expected state. */
  boolean setStatus(UUID tenant, UUID itemId, String from, String to, java.time.Instant now);
  List<Row> activeRows(UUID tenant, UUID outlet);
  /** Modifier names by order item id. */
  java.util.Map<UUID, List<String>> modifiers(UUID tenant, java.util.Collection<UUID> itemIds);
}
