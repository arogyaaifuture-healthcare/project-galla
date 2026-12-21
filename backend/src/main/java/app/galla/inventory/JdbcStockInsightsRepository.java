package app.galla.inventory;

import app.galla.inventory.StockOpsDtos.FoodCostRow;
import java.math.BigDecimal;
import java.sql.Array;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcStockInsightsRepository implements StockInsightsRepository {
  private final JdbcClient db;
  JdbcStockInsightsRepository(JdbcClient db) { this.db = db; }

  private static final String COST = """
      WITH cur AS (SELECT r.id, r.target_type, r.target_id, r.inherit_item_recipe AS inh, r.portion_factor AS pf, r.variant_id, r.menu_item_id
                   FROM recipes r WHERE r.tenant_id=:t AND r.outlet_id=:o AND r.status='ACTIVE' AND r.effective_to IS NULL AND r.target_type IN ('MENU_ITEM','VARIANT')),
      rc AS (SELECT cur.id, sum(l.quantity_base * 100 / (100 - l.wastage_percent) * coalesce(s.avg_cost,0)) AS cost, bool_and(coalesce(s.avg_cost_known,false)) AS known, count(*) AS n
             FROM cur JOIN recipe_lines l ON l.recipe_id = cur.id
             LEFT JOIN stock_levels s ON s.stock_item_id = l.stock_item_id AND s.outlet_id = :o GROUP BY cur.id),
      cost AS (SELECT cur.target_type, cur.target_id,
                      CASE WHEN cur.inh THEN ic.cost * cur.pf ELSE rc.cost END AS cost,
                      CASE WHEN cur.inh THEN coalesce(ic.known,false) ELSE coalesce(rc.known,false) END AS known
               FROM cur LEFT JOIN rc ON rc.id = cur.id
               LEFT JOIN (SELECT c2.menu_item_id AS mid, rc2.cost, rc2.known FROM cur c2 JOIN rc rc2 ON rc2.id = c2.id WHERE c2.target_type='MENU_ITEM') ic ON cur.inh AND ic.mid = (SELECT v.menu_item_id FROM item_variants v WHERE v.id = cur.target_id)
               WHERE cur.inh OR rc.n > 0)
      SELECT * FROM (
        SELECT 'MENU_ITEM' AS type, m.id AS id, m.name AS name, NULL AS parent, m.base_price AS price, cost.cost AS cost, cost.known AS known
          FROM menu_items m JOIN cost ON cost.target_type='MENU_ITEM' AND cost.target_id = m.id WHERE m.tenant_id=:t AND m.outlet_id=:o AND m.active
        UNION ALL
        SELECT 'VARIANT', v.id, v.name, m.name, v.price, cost.cost, cost.known
          FROM item_variants v JOIN menu_items m ON m.id = v.menu_item_id JOIN cost ON cost.target_type='VARIANT' AND cost.target_id = v.id WHERE m.tenant_id=:t AND m.outlet_id=:o AND m.active AND v.active
      ) x ORDER BY 4 NULLS FIRST, 3 LIMIT 2000""";

  @Override public List<FoodCostRow> foodCost(UUID t, UUID o) {
    return db.sql(COST).param("t", t).param("o", o).query((r, n) -> {
      var price = r.getBigDecimal("price"); var cost = r.getBigDecimal("cost");
      var rounded = cost == null ? null : cost.setScale(2, java.math.RoundingMode.HALF_UP);
      BigDecimal pct = rounded == null || price == null || price.signum() <= 0 ? null : rounded.multiply(BigDecimal.valueOf(100)).divide(price, 1, java.math.RoundingMode.HALF_UP);
      return new FoodCostRow(r.getString("type"), r.getObject("id", UUID.class), r.getString("name"), r.getString("parent"), price, rounded, r.getBoolean("known"), pct);
    }).list();
  }

  @Override public List<Sale> salesByDish(UUID t, UUID o, LocalDate from, LocalDate to) {
    return db.sql("""
        SELECT m.id, v.id AS vid, CASE WHEN v.id IS NULL THEN m.name ELSE m.name || ' (' || v.name || ')' END AS name,
               coalesce(v.price, m.base_price) AS price, coalesce(sum(i.quantity),0) AS qty, coalesce(sum(round(i.unit_price*i.quantity,2)),0) AS rev
        FROM menu_items m
        LEFT JOIN item_variants v ON v.menu_item_id = m.id AND v.active
        LEFT JOIN order_items i ON i.menu_item_id = m.id AND i.variant_id IS NOT DISTINCT FROM v.id AND i.status='ACTIVE' AND i.combo_role='NONE' AND NOT i.is_open_item
             AND EXISTS (SELECT 1 FROM orders od WHERE od.id = i.order_id AND od.tenant_id=:t AND od.status='PAID' AND od.business_date BETWEEN :f AND :to)
        WHERE m.tenant_id=:t AND m.outlet_id=:o AND m.active
        GROUP BY m.id, m.name, m.base_price, v.id, v.name, v.price
        ORDER BY 3 LIMIT 2000""").param("t", t).param("o", o).param("f", from).param("to", to)
        .query((r, n) -> new Sale(r.getObject(1, UUID.class), r.getObject(2, UUID.class), r.getString(3), r.getBigDecimal(4), r.getBigDecimal(5), r.getBigDecimal(6))).list();
  }

  @Override public List<LowItem> lowItems(UUID t, UUID o) {
    return db.sql("""
        SELECT i.name, i.base_unit_code, coalesce(l.on_hand,0) AS on_hand, coalesce(l.reorder_level_override, i.reorder_level) AS reorder
        FROM stock_items i LEFT JOIN stock_levels l ON l.stock_item_id = i.id AND l.outlet_id = :o
        WHERE i.tenant_id=:t AND i.active AND i.track_stock AND coalesce(l.reorder_level_override, i.reorder_level) > 0
          AND coalesce(l.on_hand,0) <= coalesce(l.reorder_level_override, i.reorder_level)
        ORDER BY i.name LIMIT 500""").param("t", t).param("o", o)
        .query((r, n) -> new LowItem(r.getString(1), r.getString(2), r.getBigDecimal(3), r.getBigDecimal(4))).list();
  }

  private static List<String> strings(Array a) throws java.sql.SQLException { return a == null ? List.of() : Arrays.asList((String[]) a.getArray()); }

  @Override public Settings settings(UUID t, UUID o) {
    return db.sql("SELECT low_stock_alerts_enabled, low_stock_recipients FROM inventory_settings WHERE outlet_id=:o AND tenant_id=:t").param("o", o).param("t", t)
        .query((r, n) -> new Settings(r.getBoolean(1), strings(r.getArray(2)))).optional().orElse(new Settings(true, List.of()));
  }
  @Override public void saveSettings(UUID t, UUID o, boolean enabled, List<String> recipients) {
    db.sql("INSERT INTO inventory_settings(outlet_id, tenant_id, low_stock_alerts_enabled, low_stock_recipients) VALUES (:o,:t,:e,string_to_array(:r, ',')) ON CONFLICT (outlet_id) DO UPDATE SET low_stock_alerts_enabled=:e, low_stock_recipients=string_to_array(:r, ','), updated_at=now()")
        .param("o", o).param("t", t).param("e", enabled).param("r", String.join(",", recipients)).update();
  }
  @Override public List<AlertOutlet> alertOutlets() {
    return db.sql("""
        SELECT o.tenant_id, o.id, o.name, coalesce(s.low_stock_recipients, '{}') AS rec FROM outlets o JOIN tenants t ON t.id = o.tenant_id
        LEFT JOIN inventory_settings s ON s.outlet_id = o.id
        WHERE o.status='ACTIVE' AND t.status='ACTIVE' AND coalesce(s.low_stock_alerts_enabled, true)""")
        .query((r, n) -> new AlertOutlet(r.getObject(1, UUID.class), r.getObject(2, UUID.class), r.getString(3), strings(r.getArray(4)))).list();
  }
  @Override public String outletName(UUID t, UUID o) {
    return db.sql("SELECT name FROM outlets WHERE id=:o AND tenant_id=:t").param("o", o).param("t", t).query(String.class).optional().orElse("");
  }
  @Override public BigDecimal movementValue(UUID t, UUID o, LocalDate d, List<String> kinds) {
    var v = db.sql("SELECT coalesce(-sum(round(m.quantity_base*m.unit_cost,2)),0) FROM stock_movements m WHERE m.tenant_id=:t AND m.outlet_id=:o AND m.business_date=:d AND m.kind IN (:k)")
        .param("t", t).param("o", o).param("d", java.sql.Date.valueOf(d)).param("k", kinds).query(BigDecimal.class).single();
    return v.setScale(2, java.math.RoundingMode.HALF_UP);
  }
}
