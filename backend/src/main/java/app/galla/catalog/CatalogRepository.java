package app.galla.catalog;
import app.galla.catalog.CatalogDtos.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
/** Storage port for item tax/station assignment, variants, modifier groups, the POS snapshot and CSV import. Tenant-scoped. */
public interface CatalogRepository {
  record NewItem(UUID categoryId, String name, String shortCode, BigDecimal price, String foodType, UUID taxProfileId, UUID stationId) {}
  boolean outletBelongsToTenant(UUID tenant, UUID outlet);
  Optional<UUID> itemOutlet(UUID tenant, UUID item);
  boolean taxProfileExists(UUID tenant, UUID id);
  boolean stationInOutlet(UUID tenant, UUID outlet, UUID id);
  void assign(UUID tenant, UUID item, UUID taxProfile, UUID station);

  List<VariantView> variants(UUID tenant, UUID item);
  VariantView createVariant(UUID tenant, UUID item, String name, BigDecimal price);
  Optional<VariantView> updateVariant(UUID tenant, UUID id, String name, BigDecimal price, Boolean active);

  List<GroupView> groups(UUID tenant, UUID outlet);
  Optional<GroupView> group(UUID tenant, UUID id);
  UUID createGroup(UUID tenant, UUID outlet, String name, int min, int max);
  boolean updateGroup(UUID tenant, UUID id, String name, Integer min, Integer max, Boolean active);
  Optional<int[]> groupLimits(UUID tenant, UUID id);
  Optional<UUID> groupOutlet(UUID tenant, UUID id);
  UUID createModifier(UUID tenant, UUID group, String name, BigDecimal price);
  boolean updateModifier(UUID tenant, UUID id, String name, BigDecimal price, Boolean active);
  Optional<UUID> modifierGroup(UUID tenant, UUID id);
  Optional<ModifierView> modifier(UUID tenant, UUID id);
  int countGroupsInOutlet(UUID tenant, UUID outlet, List<UUID> ids);
  void replaceItemGroups(UUID tenant, UUID item, List<UUID> groups);

  List<PosCategory> posCategories(UUID tenant, UUID outlet);
  List<PosItem> posItems(UUID tenant, UUID outlet);

  Optional<UUID> categoryByName(UUID tenant, UUID outlet, String name);
  UUID createCategory(UUID tenant, UUID outlet, String name);
  Optional<UUID> taxProfileByName(UUID tenant, String name);
  Optional<UUID> stationByName(UUID tenant, UUID outlet, String name);
  boolean itemExists(UUID tenant, UUID outlet, UUID category, String name);
  boolean shortCodeTaken(UUID tenant, UUID outlet, String code);
  void insertItem(UUID tenant, UUID outlet, NewItem item);

  record ComboPartRow(UUID itemId, String name, UUID variantId, String variantName, java.math.BigDecimal quantity, java.math.BigDecimal listPrice) {}
  record ItemKind(String kind, java.math.BigDecimal basePrice) {}
  java.util.Optional<ItemKind> itemKind(UUID tenant, UUID item);
  /** Switches the item to a combo with exactly these parts. The database refuses a part that is itself a combo, is of another outlet, or a variant that is not the part's own. */
  void saveCombo(UUID tenant, UUID item, List<ComboPartIn> parts);
  void clearCombo(UUID tenant, UUID item);
  List<ComboPartRow> comboParts(UUID tenant, UUID item);
  boolean usedAsComboPart(UUID tenant, UUID item);
  boolean barcodeTaken(UUID tenant, UUID outlet, String barcode, UUID exceptItem);
  void setBarcode(UUID tenant, UUID item, String barcode);
  void setPackaging(UUID tenant, UUID item, java.math.BigDecimal charge);
}
