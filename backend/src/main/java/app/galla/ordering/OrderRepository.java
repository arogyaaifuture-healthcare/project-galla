package app.galla.ordering;
import app.galla.ordering.OrderDtos.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
/** Storage port for orders, order lines and KOTs. Every method is tenant-scoped. */
public interface OrderRepository {
  record OutletClock(String timezone, int dayStartHour) {}
  record TableRow(UUID id, UUID outletId, String name, boolean active) {}
  record OrderRow(UUID id, UUID outletId, int orderNo, LocalDate businessDate, String orderType, UUID tableId, String status, long version, String orderSource, UUID tableAreaId) {}
  record MenuRow(UUID id, UUID categoryId, String name, BigDecimal basePrice, UUID taxProfileId, UUID stationId, boolean available, boolean active) {}
  record VariantRow(UUID id, String name, BigDecimal price) {}
  record ModifierRow(UUID id, UUID groupId, String name, BigDecimal price, int minSelect, int maxSelect) {}
  record DraftRow(UUID id, UUID stationId) {}
  record ItemRow(UUID id, UUID kotId, String status) {}
  record NewItem(UUID menuItemId, UUID variantId, String name, BigDecimal unitPrice, BigDecimal quantity, UUID taxProfileId, UUID stationId, String notes, String priceSource, BigDecimal listUnitPrice, UUID priceRuleId, String priceRuleName) {}

  Optional<OutletClock> outletClock(UUID tenant, UUID outlet);
  Optional<TableRow> table(UUID tenant, UUID table);
  boolean tableBusy(UUID tenant, UUID table);
  int nextOrderNo(UUID outlet, LocalDate date);
  int nextKotNo(UUID outlet, LocalDate date);
  UUID insertPartnerOrder(UUID tenant, UUID outlet, int orderNo, LocalDate date, String notes, UUID openedBy, String partnerName, String externalRef);
  UUID insertOrder(UUID tenant, UUID outlet, int orderNo, LocalDate date, String type, UUID table, Integer guests, String notes, UUID openedBy);
  /** Row-locks the order for the rest of the transaction. */
  Optional<OrderRow> lockOrder(UUID tenant, UUID id);
  Optional<OrderSummary> summary(UUID tenant, UUID id);
  long orderVersion(UUID tenant, UUID id);
  List<OrderSummary> list(UUID tenant, UUID outlet, String statusOrNull);
  String notes(UUID tenant, UUID id);
  List<ItemView> items(UUID tenant, UUID order);
  List<KotView> kots(UUID tenant, UUID order);

  Optional<MenuRow> menuItem(UUID tenant, UUID outlet, UUID id);
  List<VariantRow> variants(UUID tenant, UUID menuItem);
  List<ModifierRow> modifiers(UUID tenant, UUID menuItem);
  UUID insertItem(UUID tenant, UUID order, NewItem item, List<ModifierRow> chosen);
  Optional<ItemRow> item(UUID tenant, UUID order, UUID item);
  boolean updateDraft(UUID tenant, UUID order, UUID item, BigDecimal qtyOrNull, String notesOrNull);
  boolean deleteDraft(UUID tenant, UUID order, UUID item);
  boolean itemOnActiveBill(UUID tenant, UUID item);
  boolean hasActiveBill(UUID tenant, UUID order);
  boolean hasSentItems(UUID tenant, UUID order);
  void cancelItem(UUID tenant, UUID item, String reason);

  List<DraftRow> drafts(UUID tenant, UUID order);
  UUID insertKot(UUID tenant, UUID outlet, UUID order, int kotNo, LocalDate date, UUID station, UUID by);
  void assignKot(UUID tenant, List<UUID> items, UUID kot);

  void setStatus(UUID tenant, UUID order, String status, String cancelReasonOrNull);
  void cancelAllLines(UUID tenant, UUID order, String reason);
  void moveToTable(UUID tenant, UUID order, UUID table);
  void moveActiveItems(UUID tenant, UUID from, UUID to);
  Optional<Integer> orderNo(UUID tenant, UUID order);
}
