package app.galla.inventory;

import app.galla.inventory.StockOpsDtos.*;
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
class JdbcProductionRepository implements ProductionRepository {
  private final JdbcClient db;
  JdbcProductionRepository(JdbcClient db) { this.db = db; }

  @Override public List<PrepItemView> prepItems(UUID t) {
    var items = db.sql("SELECT id, name, base_unit_code FROM stock_items WHERE tenant_id=:t AND item_kind='PREP' AND active AND track_stock ORDER BY lower(name)").param("t", t)
        .query((r, n) -> new Object[] {r.getObject(1, UUID.class), r.getString(2), r.getString(3)}).list();
    var out = new java.util.ArrayList<PrepItemView>();
    for (var it : items) {
      var id = (UUID) it[0]; var cur = current(t, id);
      out.add(new PrepItemView(id, (String) it[1], (String) it[2], cur.map(PrepRecipe::yieldBase).orElse(BigDecimal.ZERO), cur.map(c -> lines(c.id())).orElse(List.of())));
    }
    return out;
  }
  @Override public Optional<PrepRecipe> current(UUID t, UUID prep) {
    return db.sql("SELECT id, yield_qty_base, effective_from FROM recipes WHERE tenant_id=:t AND target_type='PREP_ITEM' AND prep_stock_item_id=:i AND status='ACTIVE' AND effective_to IS NULL").param("t", t).param("i", prep)
        .query((r, n) -> new PrepRecipe(r.getObject(1, UUID.class), r.getBigDecimal(2), r.getTimestamp(3).toInstant())).optional();
  }
  @Override public List<PrepLineView> lines(UUID recipe) {
    return db.sql("SELECT l.stock_item_id, i.name, i.base_unit_code, l.quantity_base FROM recipe_lines l JOIN stock_items i ON i.id=l.stock_item_id WHERE l.recipe_id=:r ORDER BY l.line_no").param("r", recipe)
        .query((r, n) -> new PrepLineView(r.getObject(1, UUID.class), r.getString(2), r.getString(3), r.getBigDecimal(4))).list();
  }
  @Override public boolean isPrepItem(UUID t, UUID item) { return db.sql("SELECT EXISTS (SELECT 1 FROM stock_items WHERE id=:i AND tenant_id=:t AND item_kind='PREP')").param("i", item).param("t", t).query(Boolean.class).single(); }
  @Override public int nextVersion(UUID prep) { return db.sql("SELECT coalesce(max(version),0)+1 FROM recipes WHERE target_type='PREP_ITEM' AND prep_stock_item_id=:i").param("i", prep).query(Integer.class).single(); }
  @Override public UUID insertDraft(UUID t, UUID prep, int version, Instant from, BigDecimal yieldBase, UUID by) {
    return db.sql("INSERT INTO recipes(tenant_id,outlet_id,target_type,prep_stock_item_id,version,status,effective_from,yield_qty_base,created_by) VALUES (:t,NULL,'PREP_ITEM',:i,:v,'DRAFT',:f,:y,:by) RETURNING id")
        .param("t", t).param("i", prep).param("v", version).param("f", Timestamp.from(from)).param("y", yieldBase).param("by", by).query(UUID.class).single();
  }
  @Override public void insertLine(UUID recipe, int no, UUID item, BigDecimal q, String unit, BigDecimal base) {
    db.sql("INSERT INTO recipe_lines(recipe_id,line_no,stock_item_id,quantity,unit_code,quantity_base) VALUES (:r,:n,:i,:q,:u,:b)").param("r", recipe).param("n", no).param("i", item).param("q", q).param("u", unit).param("b", base).update();
  }
  @Override public void activate(UUID recipe) { db.sql("UPDATE recipes SET status='ACTIVE' WHERE id=:r").param("r", recipe).update(); }
  @Override public void endDate(UUID recipe, Instant at) { db.sql("UPDATE recipes SET effective_to=:a, status='ARCHIVED' WHERE id=:r").param("a", Timestamp.from(at)).param("r", recipe).update(); }
  @Override public void insertRun(UUID id, UUID t, UUID o, String number, UUID prep, UUID recipe, BigDecimal batches, BigDecimal output, Instant at, LocalDate bd, UUID by) {
    db.sql("INSERT INTO production_runs(id,tenant_id,outlet_id,run_number,prep_stock_item_id,recipe_id,batches,output_qty_base,produced_at,business_date,created_by) VALUES (:id,:t,:o,:n,:p,:r,:b,:q,:a,:d,:by)")
        .param("id", id).param("t", t).param("o", o).param("n", number).param("p", prep).param("r", recipe).param("b", batches).param("q", output).param("a", Timestamp.from(at)).param("d", java.sql.Date.valueOf(bd)).param("by", by).update();
  }
  private static final String RUNS = """
        SELECT p.id, p.run_number, p.prep_stock_item_id, i.name, i.base_unit_code, p.batches, p.output_qty_base, p.produced_at,
               coalesce((SELECT sum(-m.quantity_base * m.unit_cost) FROM stock_movements m WHERE m.ref_type='PRODUCTION' AND m.ref_id=p.id AND m.kind='PRODUCTION_CONSUME'), 0)
        FROM production_runs p JOIN stock_items i ON i.id=p.prep_stock_item_id WHERE p.tenant_id=:t\s""";
  private static ProductionRow row(java.sql.ResultSet r, int n) throws java.sql.SQLException {
    return new ProductionRow(r.getObject(1, UUID.class), r.getString(2), r.getObject(3, UUID.class), r.getString(4), r.getString(5), r.getBigDecimal(6), r.getBigDecimal(7),
        r.getBigDecimal(9).setScale(2, java.math.RoundingMode.HALF_UP), r.getTimestamp(8).toInstant());
  }
  @Override public List<ProductionRow> runs(UUID t, UUID o, int limit) {
    return db.sql(RUNS + "AND p.outlet_id=:o ORDER BY p.produced_at DESC, p.run_number DESC LIMIT :l").param("t", t).param("o", o).param("l", limit).query(JdbcProductionRepository::row).list();
  }
  @Override public Optional<ProductionRow> run(UUID t, UUID id) { return db.sql(RUNS + "AND p.id=:id").param("t", t).param("id", id).query(JdbcProductionRepository::row).optional(); }
}
