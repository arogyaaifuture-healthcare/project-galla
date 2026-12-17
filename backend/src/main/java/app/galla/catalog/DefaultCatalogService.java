package app.galla.catalog;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.catalog.CatalogDtos.*;
import app.galla.catalog.CatalogRepository.NewItem;
import app.galla.catalog.CatalogRepository.ItemKind;
import app.galla.common.ApiException;
import app.galla.common.Money;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultCatalogService implements CatalogService {
  static final int MAX_ROWS = 1000;
  private static final Pattern PRICE = Pattern.compile("^\\d{1,8}(\\.\\d{1,2})?$");
  private static final Pattern CODE = Pattern.compile("^[A-Za-z0-9-]{1,12}$");
  private static final Set<String> FOOD = Set.of("VEG", "NON_VEG", "EGG", "NA");
  private final CatalogRepository repo; private final AuditLog audit; private final ObjectMapper om; private final app.galla.pricing.PriceRuleService priceRules; private final app.galla.menutimes.MenuTimeService menuTimes;
  DefaultCatalogService(CatalogRepository repo, AuditLog audit, ObjectMapper om, app.galla.pricing.PriceRuleService priceRules, app.galla.menutimes.MenuTimeService menuTimes) { this.menuTimes = menuTimes; this.repo = repo; this.audit = audit; this.om = om; this.priceRules = priceRules; }

  private void log(UUID t, UUID u, String action, String type, UUID id, Map<String, Object> d) { audit.record(AuditEvent.tenantUser(t, u, action, type, id, d)); }
  private UUID itemOutlet(UUID t, UUID item) { return repo.itemOutlet(t, item).orElseThrow(() -> ApiException.notFound("Menu item")); }
  private void requireOutlet(UUID t, UUID o) { if (!repo.outletBelongsToTenant(t, o)) throw ApiException.notFound("Outlet"); }
  private static ApiException unprocessable(String c, String m) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, c, m); }
  private static BigDecimal price(String s) { return s == null ? BigDecimal.ZERO : Money.round(new BigDecimal(s)); }

  private ComboView comboView(UUID t, UUID item, ItemKind k) {
    var rows = repo.comboParts(t, item);
    var total = rows.stream().map(r -> Money.round(r.listPrice().multiply(r.quantity()))).reduce(Money.ZERO, BigDecimal::add);
    return new ComboView(item, "COMBO".equals(k.kind()), Money.round(k.basePrice()).toPlainString(),
        rows.stream().map(r -> new ComboPartView(r.itemId(), r.name(), r.variantId(), r.variantName(), r.quantity().stripTrailingZeros().toPlainString(), Money.round(r.listPrice()).toPlainString())).toList(), total.toPlainString());
  }
  @Override public ComboView combo(UUID t, UUID item) { return comboView(t, item, repo.itemKind(t, item).orElseThrow(() -> ApiException.notFound("Menu item"))); }
  @Override @Transactional public ComboView saveCombo(UUID t, UUID user, UUID item, ComboIn in) {
    var k = repo.itemKind(t, item).orElseThrow(() -> ApiException.notFound("Menu item"));
    if (repo.usedAsComboPart(t, item)) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "COMBO_NESTING_NOT_ALLOWED", "This item is part of another combo, so it cannot be a combo itself.");
    var seen = new HashSet<String>();
    for (var p : in.parts()) {
      if (p.itemId().equals(item)) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "COMBO_NESTING_NOT_ALLOWED", "A combo cannot contain itself.");
      if (new BigDecimal(p.quantity()).signum() <= 0) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "Each part needs a quantity above zero");
      if (!seen.add(p.itemId() + "|" + p.variantId())) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "COMBO_DUPLICATE_PART", "Each part can be listed once. Raise its quantity instead.");
      if (repo.itemKind(t, p.itemId()).isEmpty()) throw ApiException.notFound("Menu item");
    }
    try { repo.saveCombo(t, item, in.parts()); }
    catch (org.springframework.dao.DataIntegrityViolationException e) {
      var m = String.valueOf(e.getMostSpecificCause().getMessage());
      for (var c : List.of("COMBO_NESTING_NOT_ALLOWED", "COMBO_COMPONENT_OTHER_OUTLET", "COMBO_VARIANT_MISMATCH", "COMBO_PARENT_NOT_COMBO"))
        if (m.contains(c)) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, c, c.equals("COMBO_NESTING_NOT_ALLOWED") ? "A combo cannot contain another combo." : c.equals("COMBO_COMPONENT_OTHER_OUTLET") ? "Every part must be from this outlet's menu." : "That size does not belong to that item.");
      throw e;
    }
    log(t, user, "COMBO_SAVED", "menu_item", item, Map.of("parts", in.parts().size()));
    return comboView(t, item, repo.itemKind(t, item).orElseThrow());
  }
  @Override @Transactional public ComboView clearCombo(UUID t, UUID user, UUID item) {
    repo.itemKind(t, item).orElseThrow(() -> ApiException.notFound("Menu item"));
    repo.clearCombo(t, item);
    log(t, user, "COMBO_REMOVED", "menu_item", item, Map.of());
    return comboView(t, item, repo.itemKind(t, item).orElseThrow());
  }
  @Override @Transactional public BarcodeView setBarcode(UUID t, UUID user, UUID item, BarcodeIn in) {
    var outlet = itemOutlet(t, item);
    var code = in.barcode() == null || in.barcode().isBlank() ? null : in.barcode().trim();
    if (code != null && repo.barcodeTaken(t, outlet, code, item)) throw ApiException.conflict("BARCODE_IN_USE", "Another item in this outlet already has barcode " + code);
    repo.setBarcode(t, item, code);
    log(t, user, "ITEM_BARCODE_CHANGED", "menu_item", item, Map.of("barcode", String.valueOf(code)));
    return new BarcodeView(item, code);
  }
  @Override @Transactional public PackagingView setPackaging(UUID t, UUID user, UUID item, PackagingIn in) {
    repo.itemKind(t, item).orElseThrow(() -> ApiException.notFound("Menu item"));
    var c = Money.round(new BigDecimal(in.packagingCharge()));
    repo.setPackaging(t, item, c);
    log(t, user, "ITEM_PACKAGING_CHANGED", "menu_item", item, Map.of("charge", c.toPlainString()));
    return new PackagingView(item, c.toPlainString());
  }

  @Override @Transactional public AssignView assign(UUID t, UUID user, UUID item, AssignIn in) {
    var outlet = itemOutlet(t, item);
    if (in.taxProfileId() != null && !repo.taxProfileExists(t, in.taxProfileId())) throw ApiException.notFound("Tax profile");
    if (in.stationId() != null && !repo.stationInOutlet(t, outlet, in.stationId())) throw ApiException.notFound("Station");
    repo.assign(t, item, in.taxProfileId(), in.stationId());
    log(t, user, "ITEM_ASSIGNMENT_CHANGED", "menu_item", item, Map.of("tax", String.valueOf(in.taxProfileId()), "station", String.valueOf(in.stationId())));
    return new AssignView(item, in.taxProfileId(), in.stationId());
  }

  @Override public List<VariantView> variants(UUID t, UUID item) { itemOutlet(t, item); return repo.variants(t, item); }
  @Override @Transactional public VariantView addVariant(UUID t, UUID user, UUID item, VariantIn in) {
    itemOutlet(t, item);
    var v = repo.createVariant(t, item, in.name().trim(), price(in.price()));
    log(t, user, "VARIANT_CREATED", "menu_item", item, Map.of("name", v.name(), "price", v.price()));
    return v;
  }
  @Override @Transactional public VariantView updateVariant(UUID t, UUID user, UUID id, VariantPatch p) {
    var v = repo.updateVariant(t, id, p.name() == null ? null : p.name().trim(), p.price() == null ? null : price(p.price()), p.active()).orElseThrow(() -> ApiException.notFound("Variant"));
    log(t, user, "VARIANT_UPDATED", "item_variant", id, Map.of("name", v.name(), "price", v.price(), "active", v.active()));
    return v;
  }

  @Override public List<GroupView> groups(UUID t, UUID o) { requireOutlet(t, o); return repo.groups(t, o); }
  @Override @Transactional public GroupView createGroup(UUID t, UUID user, GroupIn in) {
    requireOutlet(t, in.outletId());
    int min = in.minSelect() == null ? 0 : in.minSelect(), max = in.maxSelect() == null ? 1 : in.maxSelect();
    if (min > max) throw unprocessable("GROUP_LIMITS", "The minimum cannot be more than the maximum");
    var id = repo.createGroup(t, in.outletId(), in.name().trim(), min, max);
    log(t, user, "MODIFIER_GROUP_CREATED", "modifier_group", id, Map.of("name", in.name().trim()));
    return repo.group(t, id).orElseThrow();
  }
  @Override @Transactional public GroupView updateGroup(UUID t, UUID user, UUID id, GroupPatch p) {
    var lim = repo.groupLimits(t, id).orElseThrow(() -> ApiException.notFound("Modifier group"));
    int min = p.minSelect() == null ? lim[0] : p.minSelect(), max = p.maxSelect() == null ? lim[1] : p.maxSelect();
    if (min > max) throw unprocessable("GROUP_LIMITS", "The minimum cannot be more than the maximum");
    repo.updateGroup(t, id, p.name() == null ? null : p.name().trim(), p.minSelect(), p.maxSelect(), p.active());
    log(t, user, "MODIFIER_GROUP_UPDATED", "modifier_group", id, Map.of("min", min, "max", max));
    return repo.group(t, id).orElseThrow();
  }
  @Override @Transactional public GroupView addModifier(UUID t, UUID user, UUID group, ModifierIn in) {
    repo.groupOutlet(t, group).orElseThrow(() -> ApiException.notFound("Modifier group"));
    var id = repo.createModifier(t, group, in.name().trim(), price(in.price()));
    log(t, user, "MODIFIER_CREATED", "modifier_group", group, Map.of("modifierId", id.toString(), "name", in.name().trim()));
    return repo.group(t, group).orElseThrow();
  }
  @Override @Transactional public GroupView updateModifier(UUID t, UUID user, UUID id, ModifierPatch p) {
    var group = repo.modifierGroup(t, id).orElseThrow(() -> ApiException.notFound("Modifier"));
    repo.updateModifier(t, id, p.name() == null ? null : p.name().trim(), p.price() == null ? null : price(p.price()), p.active());
    log(t, user, "MODIFIER_UPDATED", "modifier_group", group, Map.of("modifierId", id.toString()));
    return repo.group(t, group).orElseThrow();
  }
  @Override @Transactional public void setItemGroups(UUID t, UUID user, UUID item, ItemGroupsIn in) {
    var outlet = itemOutlet(t, item);
    var ids = in.groupIds().stream().distinct().toList();
    if (repo.countGroupsInOutlet(t, outlet, ids) != ids.size()) throw ApiException.notFound("Modifier group");
    repo.replaceItemGroups(t, item, ids);
    log(t, user, "ITEM_MODIFIER_GROUPS_SET", "menu_item", item, Map.of("count", ids.size()));
  }

  /** One snapshot for the order screen. The ETag is a hash of the content, so any change to any item changes it and an unchanged catalog costs a 304. */
  @Override public PosCatalog pos(UUID t, UUID outlet) {
    requireOutlet(t, outlet);
    var timings = menuTimes.timings(t, outlet);
    var cats = repo.posCategories(t, outlet).stream().map(c -> { var m = timings.get(c.id()); return m == null ? c : new PosCategory(c.id(), c.name(), m.servedNow(), m.servedDuring()); }).toList(); var items = repo.posItems(t, outlet); var groups = repo.groups(t, outlet).stream().filter(GroupView::active).toList(); var rules = priceRules.posRules(t, outlet);
    try {
      var digest = MessageDigest.getInstance("SHA-256").digest(om.writeValueAsBytes(List.of(cats, items, groups, rules)));
      return new PosCatalog("\"" + HexFormat.of().formatHex(digest, 0, 16) + "\"", cats, items, groups, rules);
    } catch (Exception e) { throw new IllegalStateException(e); }
  }

  @Override @Transactional public ImportResult importCsv(UUID t, UUID user, UUID outlet, ImportIn in) {
    requireOutlet(t, outlet);
    List<List<String>> rows;
    try { rows = Csv.parse(in.csv()); } catch (IllegalArgumentException e) { throw unprocessable("CSV_INVALID", e.getMessage()); }
    if (rows.isEmpty()) throw unprocessable("CSV_EMPTY", "The file has no rows");
    var header = rows.get(0).stream().map(h -> h.trim().toLowerCase().replace(' ', '_')).toList();
    for (var need : List.of("category", "name", "price")) if (!header.contains(need)) throw unprocessable("CSV_HEADER", "The first row must have the columns category, name and price (found: " + String.join(", ", header) + ")");
    var data = rows.subList(1, rows.size());
    if (data.size() > MAX_ROWS) throw unprocessable("CSV_TOO_LARGE", "At most " + MAX_ROWS + " rows can be imported at once");
    var errors = new ArrayList<RowError>(); var parsed = new ArrayList<Object[]>();   // [categoryName, NewItem-without-category]
    var seenNames = new HashSet<String>(); var seenCodes = new HashSet<String>();
    int n = 1;
    for (var r : data) {
      n++;
      java.util.function.Function<String, String> col = name -> { int i = header.indexOf(name); return i < 0 || i >= r.size() ? "" : r.get(i).trim(); };
      var cat = col.apply("category"); var name = col.apply("name"); var pr = col.apply("price"); var food = col.apply("food_type").toUpperCase().replace(' ', '_'); var code = col.apply("short_code");
      var taxName = col.apply("tax_profile"); var stName = col.apply("station");
      int before = errors.size();
      if (cat.isEmpty() || cat.length() > 80) errors.add(new RowError(n, "Category is required (up to 80 characters)"));
      if (name.isEmpty() || name.length() > 120) errors.add(new RowError(n, "Name is required (up to 120 characters)"));
      if (!PRICE.matcher(pr).matches()) errors.add(new RowError(n, "Price must be a number with at most 2 decimals"));
      if (!food.isEmpty() && !FOOD.contains(food)) errors.add(new RowError(n, "food_type must be VEG, NON_VEG, EGG or NA"));
      if (!code.isEmpty() && !CODE.matcher(code).matches()) errors.add(new RowError(n, "short_code can have letters, digits and - (up to 12)"));
      UUID tax = null, station = null;
      if (!taxName.isEmpty()) { tax = repo.taxProfileByName(t, taxName).orElse(null); if (tax == null) errors.add(new RowError(n, "Unknown tax profile \"" + taxName + "\"")); }
      if (!stName.isEmpty()) { station = repo.stationByName(t, outlet, stName).orElse(null); if (station == null) errors.add(new RowError(n, "Unknown station \"" + stName + "\"")); }
      if (errors.size() == before) {
        var key = cat.toLowerCase() + "|" + name.toLowerCase();
        if (!seenNames.add(key)) errors.add(new RowError(n, "\"" + name + "\" appears twice in " + cat));
        var existingCat = repo.categoryByName(t, outlet, cat);
        if (existingCat.isPresent() && repo.itemExists(t, outlet, existingCat.get(), name)) errors.add(new RowError(n, "\"" + name + "\" already exists in " + cat));
        if (!code.isEmpty() && (!seenCodes.add(code.toLowerCase()) || repo.shortCodeTaken(t, outlet, code))) errors.add(new RowError(n, "short_code " + code + " is already used"));
      }
      if (errors.size() == before) parsed.add(new Object[] {cat, new NewItem(null, name, code.isEmpty() ? null : code, price(pr), food.isEmpty() ? "NA" : food, tax, station)});
    }
    if (!errors.isEmpty() || in.dryRun()) return new ImportResult(in.dryRun(), data.size(), 0, errors);     // all or nothing: one bad row creates nothing
    var catIds = new java.util.HashMap<String, UUID>();
    for (var p : parsed) {
      var cat = (String) p[0]; var it = (NewItem) p[1];
      var cid = catIds.computeIfAbsent(cat.toLowerCase(), k -> repo.categoryByName(t, outlet, cat).orElseGet(() -> repo.createCategory(t, outlet, cat)));
      repo.insertItem(t, outlet, new NewItem(cid, it.name(), it.shortCode(), it.price(), it.foodType(), it.taxProfileId(), it.stationId()));
    }
    log(t, user, "MENU_IMPORTED", "outlet", outlet, Map.of("items", parsed.size()));
    return new ImportResult(false, data.size(), parsed.size(), List.of());
  }
}
