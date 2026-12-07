package app.galla.pricing;
import app.galla.pricing.PriceResolver.Rule;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcPriceRuleRepository implements PriceRuleRepository {
  private static final String SELECT = "SELECT r.id, r.name, r.scope_type, r.menu_item_id, r.variant_id, r.category_id, r.weekdays::text AS weekdays, r.start_time, r.end_time, r.valid_from, r.valid_to, r.order_types::text AS order_types, "
      + "r.action, r.price, r.percent_off, r.percent_more, r.priority, r.active, r.table_ids::text AS table_ids, r.area_ids::text AS area_ids, "
      + "ARRAY(SELECT dt.id FROM dining_tables dt WHERE dt.outlet_id = r.outlet_id AND (dt.id = ANY(r.table_ids) OR dt.area_id = ANY(r.area_ids)))::text AS covered_tables, CASE r.scope_type WHEN 'ITEM' THEN i.name WHEN 'VARIANT' THEN vi.name || ' - ' || v.name ELSE c.name END AS target_name, "
      + "COALESCE(r.menu_item_id, v.menu_item_id) AS target_item_id, CASE r.scope_type WHEN 'ITEM' THEN i.category_id WHEN 'VARIANT' THEN vi.category_id ELSE r.category_id END AS target_category_id "
      + "FROM price_rules r LEFT JOIN menu_items i ON i.id = r.menu_item_id LEFT JOIN item_variants v ON v.id = r.variant_id LEFT JOIN menu_items vi ON vi.id = v.menu_item_id LEFT JOIN menu_categories c ON c.id = r.category_id ";
  private final JdbcClient db;
  JdbcPriceRuleRepository(JdbcClient db) { this.db = db; }

  private static List<String> parts(String pgArray) { var s = pgArray.substring(1, pgArray.length() - 1); return s.isEmpty() ? List.of() : Arrays.asList(s.split(",")); }
  private static String pg(java.util.Collection<?> values) { return values.stream().map(String::valueOf).collect(Collectors.joining(",", "{", "}")); }
  private static Stored stored(ResultSet r, int i) throws SQLException {
    Set<Integer> days = parts(r.getString("weekdays")).stream().map(Integer::valueOf).collect(Collectors.toCollection(TreeSet::new));
    var rule = new Rule(r.getObject("id", UUID.class), r.getString("name"), r.getString("scope_type"), r.getObject("menu_item_id", UUID.class), r.getObject("variant_id", UUID.class), r.getObject("category_id", UUID.class),
        days, r.getObject("start_time", LocalTime.class), r.getObject("end_time", LocalTime.class), r.getObject("valid_from", LocalDate.class), r.getObject("valid_to", LocalDate.class),
        new TreeSet<>(parts(r.getString("order_types"))), r.getString("action"), r.getBigDecimal("price"), r.getBigDecimal("percent_off"), r.getInt("priority"),
        r.getBigDecimal("percent_more"), uuids(r.getString("table_ids")), uuids(r.getString("area_ids")));
    boolean limited = rule.tableRestricted();
    return new Stored(rule, r.getBoolean("active"), r.getString("target_name"), r.getObject("target_item_id", UUID.class), r.getObject("target_category_id", UUID.class), limited ? uuids(r.getString("covered_tables")) : null);
  }
  private static Set<UUID> uuids(String pgArray) { return parts(pgArray).stream().map(UUID::fromString).collect(Collectors.toCollection(TreeSet::new)); }
  private static boolean any(JdbcClient.StatementSpec s) { return !s.query().listOfRows().isEmpty(); }

  @Override public Optional<String> outletTimezone(UUID t, UUID outlet) { return db.sql("SELECT timezone FROM outlets WHERE id=:o AND tenant_id=:t").param("o", outlet).param("t", t).query(String.class).optional(); }
  @Override public Optional<UUID> ruleOutlet(UUID t, UUID rule) { return db.sql("SELECT outlet_id FROM price_rules WHERE id=:r AND tenant_id=:t").param("r", rule).param("t", t).query(UUID.class).optional(); }
  @Override public boolean itemInOutlet(UUID t, UUID outlet, UUID item) { return any(db.sql("SELECT 1 FROM menu_items WHERE id=:i AND tenant_id=:t AND outlet_id=:o").param("i", item).param("t", t).param("o", outlet)); }
  @Override public boolean itemHasSizes(UUID t, UUID item) { return any(db.sql("SELECT 1 FROM item_variants WHERE menu_item_id=:i AND tenant_id=:t AND active").param("i", item).param("t", t)); }
  @Override public int tablesInOutlet(UUID t, UUID outlet, java.util.Collection<UUID> tables) {
    return tables.isEmpty() ? 0 : db.sql("SELECT count(*) FROM dining_tables WHERE tenant_id=:t AND outlet_id=:o AND id = ANY(CAST(:ids AS uuid[]))").param("t", t).param("o", outlet).param("ids", pg(tables)).query(Integer.class).single();
  }
  @Override public int areasInOutlet(UUID t, UUID outlet, java.util.Collection<UUID> areas) {
    return areas.isEmpty() ? 0 : db.sql("SELECT count(*) FROM dining_areas WHERE tenant_id=:t AND outlet_id=:o AND id = ANY(CAST(:ids AS uuid[]))").param("t", t).param("o", outlet).param("ids", pg(areas)).query(Integer.class).single();
  }
  @Override public Optional<UUID> tableArea(UUID t, UUID outlet, UUID table) {
    return db.sql("SELECT area_id FROM dining_tables WHERE id=:i AND tenant_id=:t AND outlet_id=:o").param("i", table).param("t", t).param("o", outlet).query(UUID.class).optional();
  }
  @Override public Optional<Priced> pricedItem(UUID t, UUID outlet, UUID item) {
    return db.sql("SELECT name, category_id, base_price FROM menu_items WHERE id=:i AND tenant_id=:t AND outlet_id=:o").param("i", item).param("t", t).param("o", outlet)
        .query((r, n) -> new Priced(r.getString("name"), r.getObject("category_id", UUID.class), r.getBigDecimal("base_price"))).optional();
  }
  @Override public Optional<java.math.BigDecimal> variantPrice(UUID t, UUID item, UUID variant) {
    return db.sql("SELECT price FROM item_variants WHERE id=:v AND menu_item_id=:i AND tenant_id=:t AND active").param("v", variant).param("i", item).param("t", t).query(java.math.BigDecimal.class).optional();
  }
  @Override public boolean variantInOutlet(UUID t, UUID outlet, UUID variant) { return any(db.sql("SELECT 1 FROM item_variants v JOIN menu_items i ON i.id=v.menu_item_id WHERE v.id=:v AND v.tenant_id=:t AND i.outlet_id=:o").param("v", variant).param("t", t).param("o", outlet)); }
  @Override public boolean categoryInOutlet(UUID t, UUID outlet, UUID category) { return any(db.sql("SELECT 1 FROM menu_categories WHERE id=:c AND tenant_id=:t AND outlet_id=:o").param("c", category).param("t", t).param("o", outlet)); }
  @Override public List<Stored> rules(UUID t, UUID outlet) { return db.sql(SELECT + "WHERE r.tenant_id=:t AND r.outlet_id=:o ORDER BY r.priority DESC, lower(r.name), r.id").param("t", t).param("o", outlet).query(JdbcPriceRuleRepository::stored).list(); }
  @Override public Optional<Stored> rule(UUID t, UUID id) { return db.sql(SELECT + "WHERE r.tenant_id=:t AND r.id=:i").param("t", t).param("i", id).query(JdbcPriceRuleRepository::stored).optional(); }

  private JdbcClient.StatementSpec bind(JdbcClient.StatementSpec s, Rule r, boolean active) {
    return s.param("n", r.name()).param("sc", r.scope()).param("mi", r.itemId()).param("vi", r.variantId()).param("ci", r.categoryId()).param("wd", pg(new TreeSet<>(r.weekdays()))).param("st", r.start()).param("en", r.end())
        .param("vf", r.validFrom()).param("vt", r.validTo()).param("ot", pg(new TreeSet<>(r.orderTypes()))).param("ac", r.action()).param("pr", r.price()).param("po", r.percentOff()).param("pm", r.percentMore()).param("ti", pg(new TreeSet<>(r.tableIds()))).param("ai", pg(new TreeSet<>(r.areaIds()))).param("pri", r.priority()).param("act", active);
  }
  @Override public UUID insert(UUID t, UUID outlet, Rule r, boolean active) {
    return bind(db.sql("INSERT INTO price_rules (tenant_id, outlet_id, name, scope_type, menu_item_id, variant_id, category_id, weekdays, start_time, end_time, valid_from, valid_to, order_types, action, price, percent_off, percent_more, table_ids, area_ids, priority, active) "
        + "VALUES (:t,:o,:n,:sc,:mi,:vi,:ci,CAST(:wd AS smallint[]),:st,:en,:vf,:vt,CAST(:ot AS text[]),:ac,:pr,:po,:pm,CAST(:ti AS uuid[]),CAST(:ai AS uuid[]),:pri,:act) RETURNING id").param("t", t).param("o", outlet), r, active).query(UUID.class).single();
  }
  @Override public void update(UUID t, UUID id, Rule r, boolean active) {
    bind(db.sql("UPDATE price_rules SET name=:n, scope_type=:sc, menu_item_id=:mi, variant_id=:vi, category_id=:ci, weekdays=CAST(:wd AS smallint[]), start_time=:st, end_time=:en, valid_from=:vf, valid_to=:vt, order_types=CAST(:ot AS text[]), "
        + "action=:ac, price=:pr, percent_off=:po, percent_more=:pm, table_ids=CAST(:ti AS uuid[]), area_ids=CAST(:ai AS uuid[]), priority=:pri, active=:act, updated_at=now() WHERE id=:i AND tenant_id=:t").param("i", id).param("t", t), r, active).update();
  }
  @Override public void delete(UUID t, UUID id) { db.sql("DELETE FROM price_rules WHERE id=:i AND tenant_id=:t").param("i", id).param("t", t).update(); }
  @Override public void bumpMenuVersion(UUID t, UUID outlet) {
    db.sql("INSERT INTO outlet_menu_versions (outlet_id, tenant_id) VALUES (:o,:t) ON CONFLICT (outlet_id) DO UPDATE SET version = outlet_menu_versions.version + 1, updated_at = now()").param("o", outlet).param("t", t).update();
  }
}
