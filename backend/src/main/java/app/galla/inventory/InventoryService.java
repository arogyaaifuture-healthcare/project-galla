package app.galla.inventory;

import app.galla.inventory.InventoryDtos.*;
import java.util.List;
import java.util.UUID;

public interface InventoryService {
  List<UnitView> units();
  List<CategoryView> categories(UUID tenant);
  CategoryView addCategory(UUID tenant, UUID user, CategoryIn in);
  CategoryView changeCategory(UUID tenant, UUID user, UUID id, CategoryPatch p);
  List<VendorView> vendors(UUID tenant);
  VendorView addVendor(UUID tenant, UUID user, VendorIn in);
  VendorView changeVendor(UUID tenant, UUID user, UUID id, VendorPatch p);
  List<StockRow> items(UUID tenant, UUID outlet, String query, boolean onlyLow, boolean includeInactive);
  Summary summary(UUID tenant, UUID outlet);
  UUID addItem(UUID tenant, UUID user, ItemIn in);
  void changeItem(UUID tenant, UUID user, UUID id, ItemPatch p);
  /** Stock the shop already has when it starts using Galla. Allowed once per item and outlet; later corrections are adjustments. */
  StockRow opening(UUID tenant, UUID user, OpeningIn in);
  /** Stock thrown away or lost. A value above the outlet limit needs an owner or manager. */
  StockRow wastage(UUID tenant, UUID user, String role, WastageIn in);
  StockRow adjust(UUID tenant, UUID user, String role, AdjustIn in);
  List<AdjustmentView> adjustments(UUID tenant, UUID outlet);
  List<MovementView> movements(UUID tenant, UUID outlet, UUID item);
  SettingsView settings(UUID tenant, UUID outlet);
  SettingsView saveSettings(UUID tenant, UUID user, UUID outlet, SettingsIn in);
}
