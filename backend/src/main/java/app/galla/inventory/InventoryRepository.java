package app.galla.inventory;

import app.galla.inventory.InventoryDtos.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Storage port for stock items, vendors and the stock ledger. Quantities and cost rules are enforced again by database triggers. */
public interface InventoryRepository {
  record Item(UUID id, String name, String baseUnit, String purchaseUnit, BigDecimal purchaseToBase, boolean trackStock, boolean active) {}
  record Level(BigDecimal onHand, BigDecimal avgCost, boolean avgCostKnown, BigDecimal lastPurchaseCost) {}
  record OutletClock(String timezone, int dayStartHour) {}
  record Movement(UUID id, UUID tenant, UUID outlet, UUID item, String kind, BigDecimal quantity, BigDecimal unitCost, String costBasis, Instant at, LocalDate businessDate, UUID actor, String reason, String note, String refType, UUID refId, String dedupeKey) {}

  List<UnitView> units();
  Optional<UnitView> unit(String code);
  List<CategoryView> categories(UUID tenant);
  CategoryView insertCategory(UUID tenant, String name, int sortOrder);
  boolean updateCategory(UUID tenant, UUID id, CategoryPatch p);
  List<VendorView> vendors(UUID tenant);
  VendorView insertVendor(UUID tenant, VendorIn in);
  boolean updateVendor(UUID tenant, UUID id, VendorPatch p);
  boolean categoryExists(UUID tenant, UUID id);
  boolean vendorExists(UUID tenant, UUID id);

  List<StockRow> rows(UUID tenant, UUID outlet, String query, boolean onlyLow, boolean includeInactive);
  Optional<StockRow> row(UUID tenant, UUID outlet, UUID item);
  Optional<Item> item(UUID tenant, UUID id);
  UUID insertItem(UUID tenant, ItemIn in, String kind, BigDecimal purchaseToBase, boolean track);
  boolean updateItem(UUID tenant, UUID id, ItemPatch p);

  boolean outletExists(UUID tenant, UUID outlet);
  OutletClock clock(UUID tenant, UUID outlet);
  /** Makes sure the level row exists and locks it for this transaction. */
  Level lockLevel(UUID tenant, UUID outlet, UUID item);
  boolean hasMovements(UUID outlet, UUID item);
  /** Appends to the ledger and returns the generated line value. */
  BigDecimal insertMovement(Movement m);
  String nextNumber(UUID outlet, String kind);
  void insertAdjustment(UUID id, UUID tenant, UUID outlet, String number, String kind, UUID item, BigDecimal qty, String reason, String note, BigDecimal value, boolean needsApproval, UUID approvedBy, UUID movementId, UUID by);
  List<AdjustmentView> adjustments(UUID tenant, UUID outlet, int limit);
  List<MovementView> movements(UUID tenant, UUID outlet, UUID item, int limit);
  SettingsView settings(UUID tenant, UUID outlet);
  void saveSettings(UUID tenant, UUID outlet, SettingsIn in);
}
