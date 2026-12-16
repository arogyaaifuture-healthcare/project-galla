package app.galla.centralmenu;
import app.galla.centralmenu.CentralMenuDtos.*;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcCentralMenuRepository implements CentralMenuRepository {
  private static final String TSTATION = "(SELECT ks.id FROM kitchen_stations ks JOIN kitchen_stations ms ON ms.id = m.station_id WHERE ks.outlet_id = x.outlet_id AND ks.name = ms.name AND ks.active LIMIT 1)";
  private static final String LINK = "FROM menu_items x JOIN menu_items m ON m.id = x.source_item_id AND m.outlet_id = :s AND m.tenant_id = :t WHERE x.tenant_id = :t AND x.outlet_id = :o AND m.active AND (CAST(:only AS uuid) IS NULL OR x.id = :only)";
  private final JdbcClient db;
  JdbcCentralMenuRepository(JdbcClient db) { this.db = db; }

  private static String f(String field, String col, String master) {
    return "(NOT '" + field + "' = ANY(x.overridden_fields) AND x." + col + " IS DISTINCT FROM " + master + ")";
  }
  private static String diff(boolean overridden) {
    var parts = new String[][] { {"name", "name", "m.name"}, {"base_price", "base_price", "m.base_price"}, {"tax_profile_id", "tax_profile_id", "m.tax_profile_id"}, {"station_id", "station_id", TSTATION},
        {"available", "available", "m.available"}, {"description", "description", "m.description"}, {"packaging_charge", "packaging_charge", "m.packaging_charge"} };
    var out = new StringBuilder();
    for (var p : parts) {
      if (out.length() > 0) out.append(" OR ");
      out.append(overridden ? "('" + p[0] + "' = ANY(x.overridden_fields) AND x." + p[1] + " IS DISTINCT FROM " + p[2] + ")" : f(p[0], p[1], p[2]));
    }
    return out.toString();
  }
  private static String keep(String field, String col, String master) { return col + " = CASE WHEN '" + field + "' = ANY(x.overridden_fields) THEN x." + col + " ELSE " + master + " END"; }

  @Override public Optional<String> outletName(UUID t, UUID o) { return db.sql("SELECT name FROM outlets WHERE id = :o AND tenant_id = :t").param("o", o).param("t", t).query(String.class).optional(); }
  @Override public void markPublishing() { db.sql("SELECT set_config('galla.publishing', 'on', true)").query(String.class).single(); }
  @Override public void clearOverrides(UUID t, UUID item) { db.sql("UPDATE menu_items SET overridden_fields = '{}' WHERE id = :i AND tenant_id = :t").param("i", item).param("t", t).update(); }
  @Override public void touchVersion(UUID t, UUID o) { db.sql("INSERT INTO outlet_menu_versions (outlet_id, tenant_id) VALUES (:o,:t) ON CONFLICT (outlet_id) DO UPDATE SET version = outlet_menu_versions.version + 1, updated_at = now()").param("o", o).param("t", t).update(); }

  @Override public CentralCounts sync(UUID t, UUID s, UUID o, boolean upd, UUID only) {
    boolean whole = only == null;
    int cats = 0, groups = 0;
    if (whole) {
      db.sql("UPDATE menu_categories x SET source_category_id = c.id FROM menu_categories c WHERE x.tenant_id = :t AND x.outlet_id = :o AND c.tenant_id = :t AND c.outlet_id = :s AND c.active AND x.source_category_id IS NULL AND x.name = c.name "
          + "AND NOT EXISTS (SELECT 1 FROM menu_categories y WHERE y.outlet_id = :o AND y.source_category_id = c.id)").param("t", t).param("s", s).param("o", o).update();
      cats = db.sql("INSERT INTO menu_categories (tenant_id, outlet_id, name, sort_order, source_category_id) SELECT :t, :o, c.name, c.sort_order, c.id FROM menu_categories c WHERE c.tenant_id = :t AND c.outlet_id = :s AND c.active "
          + "AND NOT EXISTS (SELECT 1 FROM menu_categories y WHERE y.outlet_id = :o AND y.source_category_id = c.id)").param("t", t).param("s", s).param("o", o).update();
    }
    int created = 0, skippedName = 0;
    if (whole) {
      var newItems = "FROM menu_items m JOIN menu_categories tc ON tc.outlet_id = :o AND tc.source_category_id = m.category_id WHERE m.tenant_id = :t AND m.outlet_id = :s AND m.active AND m.item_kind = 'STANDARD' "
          + "AND NOT EXISTS (SELECT 1 FROM menu_items x WHERE x.outlet_id = :o AND x.source_item_id = m.id) AND %s EXISTS (SELECT 1 FROM menu_items x WHERE x.outlet_id = :o AND x.active AND x.category_id = tc.id AND lower(x.name) = lower(m.name))";
      skippedName = db.sql("SELECT count(*) " + newItems.formatted("")).param("t", t).param("s", s).param("o", o).query(Integer.class).single();
      created = db.sql("INSERT INTO menu_items (tenant_id, outlet_id, category_id, name, description, base_price, tax_profile_id, food_type, station_id, hsn_sac_code, available, packaging_charge, sort_order, source_item_id) "
          + "SELECT :t, :o, tc.id, m.name, m.description, m.base_price, m.tax_profile_id, m.food_type, (SELECT ks.id FROM kitchen_stations ks JOIN kitchen_stations ms ON ms.id = m.station_id WHERE ks.outlet_id = :o AND ks.name = ms.name AND ks.active LIMIT 1), "
          + "m.hsn_sac_code, m.available, m.packaging_charge, m.sort_order, m.id " + newItems.formatted("NOT")).param("t", t).param("s", s).param("o", o).update();
    }
    int skippedOverridden = 0, updated = 0, deactivated = 0;
    if (upd) {
      skippedOverridden = db.sql("SELECT count(*) " + LINK + " AND (" + diff(true) + ")").param("t", t).param("s", s).param("o", o).param("only", only).query(Integer.class).single();
      updated = db.sql("UPDATE menu_items x SET " + keep("name", "name", "m.name") + ", " + keep("base_price", "base_price", "m.base_price") + ", " + keep("tax_profile_id", "tax_profile_id", "m.tax_profile_id") + ", "
          + keep("station_id", "station_id", TSTATION) + ", " + keep("available", "available", "m.available") + ", " + keep("description", "description", "m.description") + ", " + keep("packaging_charge", "packaging_charge", "m.packaging_charge")
          + ", updated_at = now(), version = x.version + 1 FROM menu_items m WHERE x.tenant_id = :t AND x.outlet_id = :o AND x.source_item_id = m.id AND m.outlet_id = :s AND m.tenant_id = :t AND m.active AND (CAST(:only AS uuid) IS NULL OR x.id = :only) AND (" + diff(false) + ")")
          .param("t", t).param("s", s).param("o", o).param("only", only).update();
      if (whole) deactivated = db.sql("UPDATE menu_items x SET active = false, updated_at = now(), version = x.version + 1 FROM menu_items m WHERE x.tenant_id = :t AND x.outlet_id = :o AND x.active AND x.source_item_id = m.id AND m.outlet_id = :s AND NOT m.active")
          .param("t", t).param("s", s).param("o", o).update();
    }
    var fresh = upd ? "TRUE" : "x.created_at = now()";   // ADD_ONLY touches only what this run created
    int variants = db.sql("INSERT INTO item_variants (tenant_id, menu_item_id, name, price, sort_order) SELECT :t, x.id, v.name, v.price, v.sort_order FROM menu_items x JOIN menu_items m ON m.id = x.source_item_id AND m.outlet_id = :s "
        + "JOIN item_variants v ON v.menu_item_id = m.id AND v.active WHERE x.tenant_id = :t AND x.outlet_id = :o AND x.active AND NOT 'variants' = ANY(x.overridden_fields) AND (CAST(:only AS uuid) IS NULL OR x.id = :only) AND " + fresh
        + " AND NOT EXISTS (SELECT 1 FROM item_variants tv WHERE tv.menu_item_id = x.id AND tv.name = v.name)").param("t", t).param("s", s).param("o", o).param("only", only).update();
    if (upd) {
      variants += db.sql("UPDATE item_variants tv SET price = v.price, active = true FROM menu_items x JOIN menu_items m ON m.id = x.source_item_id AND m.outlet_id = :s JOIN item_variants v ON v.menu_item_id = m.id AND v.active "
          + "WHERE tv.menu_item_id = x.id AND tv.name = v.name AND x.tenant_id = :t AND x.outlet_id = :o AND x.active AND NOT 'variants' = ANY(x.overridden_fields) AND (CAST(:only AS uuid) IS NULL OR x.id = :only) AND (tv.price IS DISTINCT FROM v.price OR NOT tv.active)")
          .param("t", t).param("s", s).param("o", o).param("only", only).update();
      variants += db.sql("UPDATE item_variants tv SET active = false FROM menu_items x JOIN menu_items m ON m.id = x.source_item_id AND m.outlet_id = :s WHERE tv.menu_item_id = x.id AND tv.active AND x.tenant_id = :t AND x.outlet_id = :o AND NOT 'variants' = ANY(x.overridden_fields) "
          + "AND (CAST(:only AS uuid) IS NULL OR x.id = :only) AND NOT EXISTS (SELECT 1 FROM item_variants v WHERE v.menu_item_id = m.id AND v.active AND v.name = tv.name)").param("t", t).param("s", s).param("o", o).param("only", only).update();
    }
    if (whole) {
      groups = db.sql("INSERT INTO modifier_groups (tenant_id, outlet_id, name, min_select, max_select, active, source_group_id) SELECT :t, :o, g.name, g.min_select, g.max_select, g.active, g.id FROM modifier_groups g WHERE g.tenant_id = :t AND g.outlet_id = :s AND g.active "
          + "AND NOT EXISTS (SELECT 1 FROM modifier_groups x WHERE x.outlet_id = :o AND x.source_group_id = g.id)").param("t", t).param("s", s).param("o", o).update();
      if (upd) groups += db.sql("UPDATE modifier_groups x SET name = g.name, min_select = g.min_select, max_select = g.max_select, active = g.active FROM modifier_groups g WHERE x.tenant_id = :t AND x.outlet_id = :o AND x.source_group_id = g.id AND g.outlet_id = :s "
          + "AND (x.name <> g.name OR x.min_select <> g.min_select OR x.max_select <> g.max_select OR x.active <> g.active)").param("t", t).param("s", s).param("o", o).update();
      groups += db.sql("INSERT INTO modifiers (tenant_id, group_id, name, price, sort_order, active) SELECT :t, x.id, md.name, md.price, md.sort_order, md.active FROM modifier_groups x JOIN modifiers md ON md.group_id = x.source_group_id AND md.active "
          + "WHERE x.tenant_id = :t AND x.outlet_id = :o AND NOT EXISTS (SELECT 1 FROM modifiers y WHERE y.group_id = x.id AND y.name = md.name)").param("t", t).param("o", o).update();
      if (upd) groups += db.sql("UPDATE modifiers y SET price = md.price, active = md.active FROM modifier_groups x JOIN modifiers md ON md.group_id = x.source_group_id WHERE y.group_id = x.id AND y.name = md.name AND x.tenant_id = :t AND x.outlet_id = :o "
          + "AND (y.price IS DISTINCT FROM md.price OR y.active <> md.active)").param("t", t).param("o", o).update();
    }
    db.sql("INSERT INTO item_modifier_groups (menu_item_id, group_id) SELECT x.id, tg.id FROM menu_items x JOIN item_modifier_groups l ON l.menu_item_id = x.source_item_id JOIN modifier_groups tg ON tg.outlet_id = :o AND tg.source_group_id = l.group_id "
        + "WHERE x.tenant_id = :t AND x.outlet_id = :o AND x.active AND (CAST(:only AS uuid) IS NULL OR x.id = :only) AND " + fresh + " ON CONFLICT DO NOTHING").param("t", t).param("o", o).param("only", only).update();
    return new CentralCounts(cats, created, updated, skippedOverridden, skippedName, deactivated, variants, groups);
  }

  @Override public UUID insertRun(UUID t, UUID s, List<UUID> targets, String mode, UUID user, String json) {
    return db.sql("INSERT INTO menu_publish_runs (tenant_id, source_outlet_id, target_outlet_ids, mode, started_by, summary) VALUES (:t,:s,CAST(:ids AS uuid[]),:m,:u,CAST(:j AS jsonb)) RETURNING id")
        .param("t", t).param("s", s).param("ids", "{" + String.join(",", targets.stream().map(UUID::toString).toList()) + "}").param("m", mode).param("u", user).param("j", json).query(UUID.class).single();
  }
  @Override public List<RunRow> runs(UUID t, int limit) {
    return db.sql("SELECT id, source_outlet_id, mode, created_at, summary::text AS summary FROM menu_publish_runs WHERE tenant_id = :t ORDER BY created_at DESC LIMIT :l").param("t", t).param("l", limit)
        .query((r, i) -> new RunRow(r.getObject("id", UUID.class), r.getObject("source_outlet_id", UUID.class), r.getString("mode"), r.getTimestamp("created_at").toInstant(), r.getString("summary"))).list();
  }
  @Override public List<CentralOverrideView> overrides(UUID t, UUID o) {
    return db.sql("SELECT id, name, source_item_id, overridden_fields::text AS f FROM menu_items WHERE tenant_id = :t AND outlet_id = :o AND source_item_id IS NOT NULL AND cardinality(overridden_fields) > 0 AND active ORDER BY name").param("t", t).param("o", o)
        .query((r, i) -> { var raw = r.getString("f"); var inner = raw.substring(1, raw.length() - 1);
          return new CentralOverrideView(r.getObject("id", UUID.class), r.getString("name"), r.getObject("source_item_id", UUID.class), inner.isEmpty() ? List.of() : Arrays.asList(inner.split(","))); }).list();
  }
  @Override public Optional<ResetInfo> resetInfo(UUID t, UUID item) {
    return db.sql("SELECT x.id, x.outlet_id, m.outlet_id AS src FROM menu_items x JOIN menu_items m ON m.id = x.source_item_id WHERE x.id = :i AND x.tenant_id = :t").param("i", item).param("t", t)
        .query((r, i) -> new ResetInfo(r.getObject("id", UUID.class), r.getObject("outlet_id", UUID.class), r.getObject("src", UUID.class))).optional();
  }
}
