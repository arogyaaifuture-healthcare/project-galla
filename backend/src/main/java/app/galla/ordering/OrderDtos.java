package app.galla.ordering;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
public final class OrderDtos {
  private OrderDtos() {}
  private static final String QTY = "^\\d{1,4}(\\.\\d{1,3})?$";
  public record OrderIn(@NotNull UUID outletId, @NotNull @Pattern(regexp = "DINE_IN|TAKEAWAY|DELIVERY") String orderType, UUID tableId, @Min(1) @Max(500) Integer guestCount, @Size(max = 300) String notes) {}
  public record ItemIn(@NotNull UUID menuItemId, UUID variantId, @NotBlank @Pattern(regexp = QTY, message = "Quantity must be a positive number with at most 3 decimals") String quantity,
      @Size(max = 200) String notes, @Size(max = 30) List<UUID> modifierIds) {}
  /** An order that arrived from an online platform (Phase 6): always a delivery order, tagged PARTNER with the platform's own order id. */
  public record PartnerOrderIn(UUID outletId, String partnerName, String externalRef, String notes, List<ItemIn> items) {}
  /** A one-off line typed at order time (plan 25.7): no menu item, price limited by the outlet, flagged everywhere as OPEN. */
  public record OpenItemIn(@NotBlank @Size(max = 80) String name, @NotBlank @Pattern(regexp = "^\\d{1,10}(\\.\\d{1,2})?$", message = "Price must be a number with at most 2 decimals") String price, UUID taxProfileId, UUID stationId,
      @Pattern(regexp = QTY, message = "Quantity must be a positive number with at most 3 decimals") String quantity, @Size(max = 200) String notes) {}
  public record SaveAsMenuIn(@NotNull UUID categoryId) {}
  public record SavedMenuItem(UUID menuItemId, String name, String price) {}
  public record ItemPatch(@Pattern(regexp = QTY, message = "Quantity must be a positive number with at most 3 decimals") String quantity, @Size(max = 200) String notes) {}
  public record ReasonIn(@NotBlank @Size(max = 200) String reason) {}
  public record TransferIn(@NotNull UUID tableId) {}
  public record MergeIn(@NotNull UUID sourceOrderId) {}

  public record ModifierView(String name, String price) {}
  public record ItemView(UUID id, UUID menuItemId, UUID variantId, String name, String quantity, String unitPrice, String lineTotal, String notes, String status, UUID kotId, Integer kotNo,
      UUID stationId, List<ModifierView> modifiers, String kitchenStatus, String priceRuleName, String listUnitPrice, boolean openItem, String comboRole, UUID comboParentId) {}
  public record KotView(UUID id, int kotNo, UUID stationId, String stationName, String status, Instant createdAt, List<UUID> itemIds) {}
  public record OrderSummary(UUID id, UUID outletId, int orderNo, LocalDate businessDate, String orderType, UUID tableId, String tableName, String status, Integer guestCount, String subtotal, int itemCount, Instant createdAt,
      /** The number printed on the counter's own slip when the order was made offline, e.g. "C-12" (null for other orders). */ String deviceOrderNo, boolean needsAttention, String attentionReason) {}
  public record OrderDetail(OrderSummary order, String notes, long version, List<ItemView> items, List<KotView> kots) {}
}
