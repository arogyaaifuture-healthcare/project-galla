package app.galla.inventory;

import app.galla.inventory.RecipeDtos.*;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcRecipeRepository implements RecipeRepository {
  private final JdbcClient db;
  JdbcRecipeRepository(JdbcClient db) { this.db = db; }
  private static Instant ts(java.sql.ResultSet r, String c) throws java.sql.SQLException { var t = r.getTimestamp(c); return t == null ? null : t.toInstant(); }
  private static String col(String type) { return switch (type) { case "MENU_ITEM" -> "menu_item_id"; case "VARIANT" -> "variant_id"; case "MODIFIER" -> "modifier_id"; default -> throw new IllegalArgumentException(type); }; }

  @Override public Optional<TargetFacts> target(UUID t, UUID o, String type, UUID id) {
    var sql = switch (type) {
      case "MENU_ITEM" -> "SELECT name, NULL AS parent, id AS item, base_price AS price FROM menu_items WHERE id=:i AND tenant_id=:t AND outlet_id=:o";
      case "VARIANT" -> "SELECT v.name, m.name AS parent, m.id AS item, v.price FROM item_variants v JOIN menu_items m ON m.id=v.menu_item_id WHERE v.id=:i AND m.tenant_id=:t AND m.outlet_id=:o";
      case "MODIFIER" -> "SELECT md.name, g.name AS parent, NULL AS item, md.price FROM modifiers md JOIN modifier_groups g ON g.id=md.group_id WHERE md.id=:i AND md.tenant_id=:t AND g.outlet_id=:o";
      default -> throw new IllegalArgumentException(type);
    };
    return db.sql(sql).param("i", id).param("t", t).param("o", o).query((r, n) -> new TargetFacts(r.getString("name"), r.getString("parent"), r.getObject("item", UUID.class), r.getBigDecimal("price"))).optional();
  }

  @Override public List<RecipeTarget> targets(UUID t, UUID o) {
    return db.sql("""
        WITH cur AS (SELECT r.target_type, r.target_id, r.inherit_item_recipe AS inh, (SELECT count(*) FROM recipe_lines l WHERE l.recipe_id = r.id) AS n
                     FROM recipes r WHERE r.tenant_id=:t AND r.outlet_id=:o AND r.status='ACTIVE' AND r.effective_to IS NULL)
        SELECT 'MENU_ITEM' AS type, m.id, m.id AS item, m.name, NULL AS parent, c.name AS category, m.base_price AS price, coalesce(cur.n,0) AS n, coalesce(cur.inh,false) AS inh, cur.target_id IS NOT NULL AS has, 0 AS ord
          FROM menu_items m JOIN menu_categories c ON c.id=m.category_id LEFT JOIN cur ON cur.target_type='MENU_ITEM' AND cur.target_id=m.id
          WHERE m.tenant_id=:t AND m.outlet_id=:o AND m.active AND NOT EXISTS (SELECT 1 FROM combo_components cc WHERE cc.combo_item_id=m.id)
        UNION ALL
        SELECT 'VARIANT', v.id, m.id, v.name, m.name, c.name, v.price, coalesce(cur.n,0), coalesce(cur.inh,false), cur.target_id IS NOT NULL, 1
          FROM item_variants v JOIN menu_items m ON m.id=v.menu_item_id JOIN menu_categories c ON c.id=m.category_id LEFT JOIN cur ON cur.target_type='VARIANT' AND cur.target_id=v.id
          WHERE m.tenant_id=:t AND m.outlet_id=:o AND m.active AND v.active
        UNION ALL
        SELECT 'MODIFIER', md.id, NULL, md.name, g.name, NULL, md.price, coalesce(cur.n,0), false, cur.target_id IS NOT NULL, 2
          FROM modifiers md JOIN modifier_groups g ON g.id=md.group_id LEFT JOIN cur ON cur.target_type='MODIFIER' AND cur.target_id=md.id
          WHERE md.tenant_id=:t AND g.outlet_id=:o AND md.active AND g.active
        ORDER BY ord, category NULLS LAST, name LIMIT 3000""").param("t", t).param("o", o)
        .query((r, n) -> new RecipeTarget(r.getString("type"), r.getObject("id", UUID.class), r.getObject("item", UUID.class), r.getString("name"), r.getString("parent"), r.getString("category"), r.getBigDecimal("price"), r.getBoolean("has"), r.getBoolean("inh"), r.getInt("n"))).list();
  }

  private static final String ROW = "SELECT id, version, inherit_item_recipe, portion_factor, note, effective_from, effective_to FROM recipes WHERE tenant_id=:t AND outlet_id=:o AND ";
  private static Row row(java.sql.ResultSet r, int n) throws java.sql.SQLException { return new Row(r.getObject(1, UUID.class), r.getInt(2), r.getBoolean(3), r.getBigDecimal(4), r.getString(5), ts(r, "effective_from"), ts(r, "effective_to")); }
  @Override public Optional<Row> current(UUID t, UUID o, String type, UUID id) {
    return db.sql(ROW + "target_type=:ty AND " + col(type) + "=:i AND status='ACTIVE' AND effective_to IS NULL").param("t", t).param("o", o).param("ty", type).param("i", id).query(JdbcRecipeRepository::row).optional();
  }
  @Override public Optional<Row> effective(UUID t, UUID o, String type, UUID id, Instant at) {
    return db.sql(ROW + "target_type=:ty AND " + col(type) + "=:i AND status IN ('ACTIVE','ARCHIVED') AND effective_from <= :a AND (effective_to IS NULL OR effective_to > :a) ORDER BY version DESC LIMIT 1")
        .param("t", t).param("o", o).param("ty", type).param("i", id).param("a", Timestamp.from(at)).query(JdbcRecipeRepository::row).optional();
  }
  @Override public List<Line> lines(UUID recipe, UUID o) {
    return db.sql("""
        SELECT l.stock_item_id, i.name, i.base_unit_code, i.item_kind, i.track_stock, l.unit_code, l.quantity, l.quantity_base, l.wastage_percent, coalesce(sl.avg_cost,0) AS avg_cost, coalesce(sl.avg_cost_known,false) AS known
        FROM recipe_lines l JOIN stock_items i ON i.id=l.stock_item_id LEFT JOIN stock_levels sl ON sl.stock_item_id=l.stock_item_id AND sl.outlet_id=:o
        WHERE l.recipe_id=:r ORDER BY l.line_no""").param("r", recipe).param("o", o)
        .query((r, n) -> new Line(r.getObject(1, UUID.class), r.getString(2), r.getString(3), r.getString(4), r.getBoolean(5), r.getString(6), r.getBigDecimal(7), r.getBigDecimal(8), r.getBigDecimal(9), r.getBigDecimal(10), r.getBoolean(11))).list();
  }
  @Override public int nextVersion(String type, UUID id) {
    return db.sql("SELECT coalesce(max(version),0)+1 FROM recipes WHERE target_type=:ty AND " + col(type) + "=:i").param("ty", type).param("i", id).query(Integer.class).single();
  }
  @Override public UUID insertDraft(UUID t, UUID o, String type, UUID id, int version, Instant from, boolean inherit, BigDecimal pf, String note, UUID by) {
    return db.sql("INSERT INTO recipes(tenant_id,outlet_id,target_type," + col(type) + ",version,status,effective_from,inherit_item_recipe,portion_factor,note,created_by) VALUES (:t,:o,:ty,:i,:v,'DRAFT',:f,:h,:p,:n,:by) RETURNING id")
        .param("t", t).param("o", o).param("ty", type).param("i", id).param("v", version).param("f", Timestamp.from(from)).param("h", inherit).param("p", pf).param("n", note, java.sql.Types.VARCHAR).param("by", by).query(UUID.class).single();
  }
  @Override public void insertLine(UUID recipe, int no, UUID item, BigDecimal q, String unit, BigDecimal base, BigDecimal wastage) {
    db.sql("INSERT INTO recipe_lines(recipe_id,line_no,stock_item_id,quantity,unit_code,quantity_base,wastage_percent) VALUES (:r,:n,:i,:q,:u,:b,:w)").param("r", recipe).param("n", no).param("i", item).param("q", q).param("u", unit).param("b", base).param("w", wastage).update();
  }
  @Override public void activate(UUID recipe) { db.sql("UPDATE recipes SET status='ACTIVE' WHERE id=:r").param("r", recipe).update(); }
  @Override public void endDate(UUID recipe, Instant at) { db.sql("UPDATE recipes SET effective_to=:a, status='ARCHIVED' WHERE id=:r").param("a", Timestamp.from(at)).param("r", recipe).update(); }
  @Override public boolean outletHasRecipes(UUID o) { return db.sql("SELECT EXISTS (SELECT 1 FROM recipes WHERE outlet_id=:o AND status IN ('ACTIVE','ARCHIVED'))").param("o", o).query(Boolean.class).single(); }

  @Override public List<NoRecipeRow> noRecipe(UUID t, UUID o, LocalDate from, LocalDate to) {
    return db.sql("""
        SELECT m.id AS item, s.variant_id, m.name || coalesce(' (' || v.name || ')', '') AS name, s.reason, sum(s.quantity) AS units, sum(s.line_net_amount) AS sales, max(c.consumed_at) AS last_sold
        FROM stock_consumption_skips s JOIN stock_consumptions c ON c.id=s.consumption_id JOIN menu_items m ON m.id=s.menu_item_id LEFT JOIN item_variants v ON v.id=s.variant_id
        WHERE c.tenant_id=:t AND c.outlet_id=:o AND c.business_date BETWEEN :f AND :e
        GROUP BY m.id, s.variant_id, m.name, v.name, s.reason ORDER BY sum(s.line_net_amount) DESC LIMIT 500""")
        .param("t", t).param("o", o).param("f", java.sql.Date.valueOf(from)).param("e", java.sql.Date.valueOf(to))
        .query((r, n) -> new NoRecipeRow(r.getObject("item", UUID.class), r.getObject("variant_id", UUID.class), r.getString("name"), r.getString("reason"), r.getBigDecimal("units"), r.getBigDecimal("sales"), ts(r, "last_sold"))).list();
  }
  @Override public BigDecimal coveragePercent(UUID t, UUID o, LocalDate from, LocalDate to) {
    return db.sql("SELECT CASE WHEN sum(covered_net_amount + uncovered_net_amount) = 0 THEN NULL ELSE round(100 * sum(covered_net_amount) / sum(covered_net_amount + uncovered_net_amount), 2) END FROM stock_consumptions WHERE tenant_id=:t AND outlet_id=:o AND business_date BETWEEN :f AND :e")
        .param("t", t).param("o", o).param("f", java.sql.Date.valueOf(from)).param("e", java.sql.Date.valueOf(to)).query(BigDecimal.class).optional().orElse(null);
  }
}
