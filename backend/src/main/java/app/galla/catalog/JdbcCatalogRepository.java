package app.galla.catalog;
import app.galla.catalog.CatalogDtos.*;
import app.galla.common.Money;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcCatalogRepository implements CatalogRepository {
  private final JdbcClient db;
  JdbcCatalogRepository(JdbcClient db) { this.db = db; }
  private static String m(BigDecimal v) { return Money.round(v).toPlainString(); }
  private boolean any(String sql, Map<String, Object> p) { var s = db.sql(sql); for (var e : p.entrySet()) s = s.param(e.getKey(), e.getValue()); return !s.query().listOfRows().isEmpty(); }

  @Override public boolean outletBelongsToTenant(UUID t, UUID o) { return any("SELECT 1 FROM outlets WHERE id=:o AND tenant_id=:t", Map.of("o", o, "t", t)); }
  @Override public Optional<UUID> itemOutlet(UUID t, UUID i) { return db.sql("SELECT outlet_id FROM menu_items WHERE id=:i AND tenant_id=:t").param("i", i).param("t", t).query(UUID.class).optional(); }
  @Override public boolean taxProfileExists(UUID t, UUID id) { return any("SELECT 1 FROM tax_profiles WHERE id=:i AND tenant_id=:t AND active", Map.of("i", id, "t", t)); }
  @Override public boolean stationInOutlet(UUID t, UUID o, UUID id) { return any("SELECT 1 FROM kitchen_stations WHERE id=:i AND tenant_id=:t AND outlet_id=:o AND active", Map.of("i", id, "t", t, "o", o)); }
  @Override public void assign(UUID t, UUID item, UUID tax, UUID station) {
    db.sql("UPDATE menu_items SET tax_profile_id=:x, station_id=:s, updated_at=now(), version=version+1 WHERE id=:i AND tenant_id=:t").param("x", tax).param("s", station).param("i", item).param("t", t).update();
  }

  private static VariantView variant(java.sql.ResultSet r, int i) throws java.sql.SQLException { return new VariantView(r.getObject("id", UUID.class), r.getString("name"), m(r.getBigDecimal("price")), r.getBoolean("active")); }
  @Override public List<VariantView> variants(UUID t, UUID item) { return db.sql("SELECT id,name,price,active FROM item_variants WHERE menu_item_id=:i AND tenant_id=:t ORDER BY sort_order, name").param("i", item).param("t", t).query(JdbcCatalogRepository::variant).list(); }
  @Override public VariantView createVariant(UUID t, UUID item, String name, BigDecimal price) {
    return db.sql("INSERT INTO item_variants(tenant_id,menu_item_id,name,price,sort_order) VALUES (:t,:i,:n,:p,(SELECT COALESCE(max(sort_order),0)+1 FROM item_variants WHERE menu_item_id=:i)) RETURNING id,name,price,active")
        .param("t", t).param("i", item).param("n", name).param("p", price).query(JdbcCatalogRepository::variant).single();
  }
  @Override public Optional<VariantView> updateVariant(UUID t, UUID id, String name, BigDecimal price, Boolean active) {
    return db.sql("UPDATE item_variants SET name=coalesce(:n,name), price=coalesce(:p,price), active=coalesce(:a,active) WHERE id=:i AND tenant_id=:t RETURNING id,name,price,active")
        .param("n", name).param("p", price).param("a", active).param("i", id).param("t", t).query(JdbcCatalogRepository::variant).optional();
  }

  private List<ModifierView> modifiers(UUID t, UUID group) {
    return db.sql("SELECT id,name,price,active FROM modifiers WHERE group_id=:g AND tenant_id=:t ORDER BY sort_order, name").param("g", group).param("t", t)
        .query((r, i) -> new ModifierView(r.getObject("id", UUID.class), r.getString("name"), m(r.getBigDecimal("price")), r.getBoolean("active"))).list();
  }
  private GroupView group(java.sql.ResultSet r, UUID t) throws java.sql.SQLException {
    var id = r.getObject("id", UUID.class);
    return new GroupView(id, r.getString("name"), r.getInt("min_select"), r.getInt("max_select"), r.getBoolean("active"), modifiers(t, id));
  }
  @Override public List<GroupView> groups(UUID t, UUID o) { return db.sql("SELECT id,name,min_select,max_select,active FROM modifier_groups WHERE tenant_id=:t AND outlet_id=:o ORDER BY name").param("t", t).param("o", o).query((r, i) -> group(r, t)).list(); }
  @Override public Optional<GroupView> group(UUID t, UUID id) { return db.sql("SELECT id,name,min_select,max_select,active FROM modifier_groups WHERE tenant_id=:t AND id=:i").param("t", t).param("i", id).query((r, i) -> group(r, t)).optional(); }
  @Override public UUID createGroup(UUID t, UUID o, String name, int min, int max) {
    return db.sql("INSERT INTO modifier_groups(tenant_id,outlet_id,name,min_select,max_select) VALUES (:t,:o,:n,:mi,:ma) RETURNING id").param("t", t).param("o", o).param("n", name).param("mi", min).param("ma", max).query(UUID.class).single();
  }
  @Override public boolean updateGroup(UUID t, UUID id, String name, Integer min, Integer max, Boolean active) {
    return db.sql("UPDATE modifier_groups SET name=coalesce(:n,name), min_select=coalesce(:mi,min_select), max_select=coalesce(:ma,max_select), active=coalesce(:a,active) WHERE id=:i AND tenant_id=:t")
        .param("n", name).param("mi", min).param("ma", max).param("a", active).param("i", id).param("t", t).update() == 1;
  }
  @Override public Optional<int[]> groupLimits(UUID t, UUID id) { return db.sql("SELECT min_select,max_select FROM modifier_groups WHERE id=:i AND tenant_id=:t").param("i", id).param("t", t).query((r, i) -> new int[] {r.getInt(1), r.getInt(2)}).optional(); }
  @Override public Optional<UUID> groupOutlet(UUID t, UUID id) { return db.sql("SELECT outlet_id FROM modifier_groups WHERE id=:i AND tenant_id=:t").param("i", id).param("t", t).query(UUID.class).optional(); }
  @Override public UUID createModifier(UUID t, UUID g, String name, BigDecimal price) {
    return db.sql("INSERT INTO modifiers(tenant_id,group_id,name,price,sort_order) VALUES (:t,:g,:n,:p,(SELECT COALESCE(max(sort_order),0)+1 FROM modifiers WHERE group_id=:g)) RETURNING id").param("t", t).param("g", g).param("n", name).param("p", price).query(UUID.class).single();
  }
  @Override public boolean updateModifier(UUID t, UUID id, String name, BigDecimal price, Boolean active) {
    return db.sql("UPDATE modifiers SET name=coalesce(:n,name), price=coalesce(:p,price), active=coalesce(:a,active) WHERE id=:i AND tenant_id=:t").param("n", name).param("p", price).param("a", active).param("i", id).param("t", t).update() == 1;
  }
  @Override public Optional<UUID> modifierGroup(UUID t, UUID id) { return db.sql("SELECT group_id FROM modifiers WHERE id=:i AND tenant_id=:t").param("i", id).param("t", t).query(UUID.class).optional(); }
  @Override public Optional<ModifierView> modifier(UUID t, UUID id) {
    return db.sql("SELECT id,name,price,active FROM modifiers WHERE id=:i AND tenant_id=:t").param("i", id).param("t", t).query((r, i) -> new ModifierView(r.getObject("id", UUID.class), r.getString("name"), m(r.getBigDecimal("price")), r.getBoolean("active"))).optional();
  }
  @Override public int countGroupsInOutlet(UUID t, UUID o, List<UUID> ids) {
    int n = 0; for (var id : ids) if (any("SELECT 1 FROM modifier_groups WHERE id=:i AND tenant_id=:t AND outlet_id=:o", Map.of("i", id, "t", t, "o", o))) n++; return n;
  }
  @Override public void replaceItemGroups(UUID t, UUID item, List<UUID> groups) {
    db.sql("DELETE FROM item_modifier_groups WHERE menu_item_id=:i AND menu_item_id IN (SELECT id FROM menu_items WHERE tenant_id=:t)").param("i", item).param("t", t).update();
    for (var g : groups) db.sql("INSERT INTO item_modifier_groups(menu_item_id,group_id) VALUES (:i,:g)").param("i", item).param("g", g).update();
    db.sql("UPDATE menu_items SET updated_at=now(), version=version+1 WHERE id=:i AND tenant_id=:t").param("i", item).param("t", t).update();
  }

  @Override public List<PosCategory> posCategories(UUID t, UUID o) { return db.sql("SELECT id,name FROM menu_categories WHERE tenant_id=:t AND outlet_id=:o AND active ORDER BY sort_order, name").param("t", t).param("o", o).query((r, i) -> new PosCategory(r.getObject("id", UUID.class), r.getString("name"), true, null)).list(); }
  @Override public List<PosItem> posItems(UUID t, UUID o) {
    Map<UUID, List<VariantView>> vars = new HashMap<>(); Map<UUID, List<UUID>> groups = new HashMap<>();
    db.sql("SELECT v.id,v.name,v.price,v.active,v.menu_item_id FROM item_variants v JOIN menu_items i ON i.id=v.menu_item_id WHERE i.tenant_id=:t AND i.outlet_id=:o AND v.active ORDER BY v.sort_order, v.name").param("t", t).param("o", o)
        .query((r, i) -> { vars.computeIfAbsent(r.getObject("menu_item_id", UUID.class), k -> new ArrayList<>()).add(variant(r, 0)); return 0; }).list();
    db.sql("SELECT x.menu_item_id, x.group_id FROM item_modifier_groups x JOIN menu_items i ON i.id=x.menu_item_id JOIN modifier_groups g ON g.id=x.group_id AND g.active WHERE i.tenant_id=:t AND i.outlet_id=:o ORDER BY g.name").param("t", t).param("o", o)
        .query((r, i) -> { groups.computeIfAbsent(r.getObject(1, UUID.class), k -> new ArrayList<>()).add(r.getObject(2, UUID.class)); return 0; }).list();
    return db.sql("""
        SELECT m.id,m.category_id,m.name,m.short_code,m.base_price,m.food_type,m.available,m.tax_profile_id,m.station_id,m.item_kind,m.packaging_charge,m.barcode,m.description,
               COALESCE((SELECT count(*) FROM order_items oi WHERE oi.tenant_id=m.tenant_id AND oi.menu_item_id=m.id AND oi.status='ACTIVE' AND oi.created_at > now() - interval '30 days'), 0) AS sold
        FROM menu_items m WHERE m.tenant_id=:t AND m.outlet_id=:o AND m.active ORDER BY m.sort_order, m.name""").param("t", t).param("o", o)
        .query((r, i) -> { var id = r.getObject("id", UUID.class);
          return new PosItem(id, r.getObject("category_id", UUID.class), r.getString("name"), r.getString("short_code"), m(r.getBigDecimal("base_price")), r.getString("food_type"), r.getBoolean("available"),
              r.getObject("tax_profile_id", UUID.class), r.getObject("station_id", UUID.class), vars.getOrDefault(id, List.of()), groups.getOrDefault(id, List.of()), r.getInt("sold"), r.getString("item_kind"), m(r.getBigDecimal("packaging_charge")), r.getString("barcode"), r.getString("description")); }).list();
  }

  @Override public Optional<UUID> categoryByName(UUID t, UUID o, String name) { return db.sql("SELECT id FROM menu_categories WHERE tenant_id=:t AND outlet_id=:o AND lower(name)=lower(:n)").param("t", t).param("o", o).param("n", name).query(UUID.class).optional(); }
  @Override public UUID createCategory(UUID t, UUID o, String name) { return db.sql("INSERT INTO menu_categories(tenant_id,outlet_id,name) VALUES (:t,:o,:n) RETURNING id").param("t", t).param("o", o).param("n", name).query(UUID.class).single(); }
  @Override public Optional<UUID> taxProfileByName(UUID t, String name) { return db.sql("SELECT id FROM tax_profiles WHERE tenant_id=:t AND active AND lower(name)=lower(:n)").param("t", t).param("n", name).query(UUID.class).optional(); }
  @Override public Optional<UUID> stationByName(UUID t, UUID o, String name) { return db.sql("SELECT id FROM kitchen_stations WHERE tenant_id=:t AND outlet_id=:o AND active AND lower(name)=lower(:n)").param("t", t).param("o", o).param("n", name).query(UUID.class).optional(); }
  @Override public boolean itemExists(UUID t, UUID o, UUID cat, String name) { return any("SELECT 1 FROM menu_items WHERE tenant_id=:t AND outlet_id=:o AND category_id=:c AND active AND lower(name)=lower(:n)", Map.of("t", t, "o", o, "c", cat, "n", name)); }
  @Override public boolean shortCodeTaken(UUID t, UUID o, String code) { return any("SELECT 1 FROM menu_items WHERE tenant_id=:t AND outlet_id=:o AND active AND lower(short_code)=lower(:c)", Map.of("t", t, "o", o, "c", code)); }
  @Override public void insertItem(UUID t, UUID o, NewItem n) {
    db.sql("INSERT INTO menu_items(tenant_id,outlet_id,category_id,name,short_code,base_price,food_type,tax_profile_id,station_id) VALUES (:t,:o,:c,:n,:sc,:p,:f,:x,:s)")
        .param("t", t).param("o", o).param("c", n.categoryId()).param("n", n.name()).param("sc", n.shortCode()).param("p", n.price()).param("f", n.foodType()).param("x", n.taxProfileId()).param("s", n.stationId()).update();
  }

  @Override public Optional<ItemKind> itemKind(UUID t, UUID item) { return db.sql("SELECT item_kind, base_price FROM menu_items WHERE id=:i AND tenant_id=:t").param("i", item).param("t", t).query((r, i) -> new ItemKind(r.getString(1), r.getBigDecimal(2))).optional(); }
  @Override public void saveCombo(UUID t, UUID item, List<ComboPartIn> parts) {
    db.sql("DELETE FROM combo_components WHERE combo_item_id=:i AND tenant_id=:t").param("i", item).param("t", t).update();
    db.sql("UPDATE menu_items SET item_kind='COMBO', updated_at=now(), version=version+1 WHERE id=:i AND tenant_id=:t").param("i", item).param("t", t).update();
    int n = 0;
    for (var p : parts) db.sql("INSERT INTO combo_components(tenant_id,combo_item_id,component_item_id,component_variant_id,quantity,sort_order) VALUES (:t,:c,:p,:v,:q,:s)")
        .param("t", t).param("c", item).param("p", p.itemId()).param("v", p.variantId()).param("q", new BigDecimal(p.quantity())).param("s", n++).update();
  }
  @Override public void clearCombo(UUID t, UUID item) {
    db.sql("DELETE FROM combo_components WHERE combo_item_id=:i AND tenant_id=:t").param("i", item).param("t", t).update();
    db.sql("UPDATE menu_items SET item_kind='STANDARD', updated_at=now(), version=version+1 WHERE id=:i AND tenant_id=:t").param("i", item).param("t", t).update();
  }
  @Override public List<ComboPartRow> comboParts(UUID t, UUID item) {
    return db.sql("""
        SELECT c.component_item_id, m.name, c.component_variant_id, v.name AS vn, c.quantity, coalesce(v.price, m.base_price) AS price
        FROM combo_components c JOIN menu_items m ON m.id=c.component_item_id LEFT JOIN item_variants v ON v.id=c.component_variant_id
        WHERE c.combo_item_id=:i AND c.tenant_id=:t ORDER BY c.sort_order, m.name""").param("i", item).param("t", t)
        .query((r, i) -> new ComboPartRow(r.getObject(1, UUID.class), r.getString(2), r.getObject(3, UUID.class), r.getString(4), r.getBigDecimal(5), r.getBigDecimal(6))).list();
  }
  @Override public boolean usedAsComboPart(UUID t, UUID item) { return db.sql("SELECT count(*) FROM combo_components WHERE component_item_id=:i AND tenant_id=:t").param("i", item).param("t", t).query(Integer.class).single() > 0; }
  @Override public boolean barcodeTaken(UUID t, UUID o, String code, UUID except) { return db.sql("SELECT count(*) FROM menu_items WHERE tenant_id=:t AND outlet_id=:o AND active AND barcode=:b AND id<>:e").param("t", t).param("o", o).param("b", code).param("e", except).query(Integer.class).single() > 0; }
  @Override public void setBarcode(UUID t, UUID item, String code) { db.sql("UPDATE menu_items SET barcode=:b, updated_at=now(), version=version+1 WHERE id=:i AND tenant_id=:t").param("b", code).param("i", item).param("t", t).update(); }
  @Override public void setPackaging(UUID t, UUID item, BigDecimal c) { db.sql("UPDATE menu_items SET packaging_charge=:c, updated_at=now(), version=version+1 WHERE id=:i AND tenant_id=:t").param("c", c).param("i", item).param("t", t).update(); }
}
