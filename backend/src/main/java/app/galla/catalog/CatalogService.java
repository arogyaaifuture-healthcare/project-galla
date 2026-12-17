package app.galla.catalog;
import app.galla.catalog.CatalogDtos.*;
import java.util.List;
import java.util.UUID;
public interface CatalogService {
  AssignView assign(UUID tenant, UUID user, UUID item, AssignIn in);
  List<VariantView> variants(UUID tenant, UUID item);
  VariantView addVariant(UUID tenant, UUID user, UUID item, VariantIn in);
  VariantView updateVariant(UUID tenant, UUID user, UUID id, VariantPatch p);
  List<GroupView> groups(UUID tenant, UUID outlet);
  GroupView createGroup(UUID tenant, UUID user, GroupIn in);
  GroupView updateGroup(UUID tenant, UUID user, UUID id, GroupPatch p);
  GroupView addModifier(UUID tenant, UUID user, UUID group, ModifierIn in);
  GroupView updateModifier(UUID tenant, UUID user, UUID id, ModifierPatch p);
  void setItemGroups(UUID tenant, UUID user, UUID item, ItemGroupsIn in);
  PosCatalog pos(UUID tenant, UUID outlet);
  ImportResult importCsv(UUID tenant, UUID user, UUID outlet, ImportIn in);

  ComboView combo(UUID tenant, UUID item);
  ComboView saveCombo(UUID tenant, UUID user, UUID item, ComboIn in);
  ComboView clearCombo(UUID tenant, UUID user, UUID item);
  BarcodeView setBarcode(UUID tenant, UUID user, UUID item, BarcodeIn in);
  PackagingView setPackaging(UUID tenant, UUID user, UUID item, PackagingIn in);
}
