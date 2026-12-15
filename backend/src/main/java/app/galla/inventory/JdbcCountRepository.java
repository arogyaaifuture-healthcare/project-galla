package app.galla.inventory;

import app.galla.inventory.CountDtos.*;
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
class JdbcCountRepository implements CountRepository {
  private final JdbcClient db;
  JdbcCountRepository(JdbcClient db) { this.db = db; }
  private static Instant ts(java.sql.ResultSet r, String c) throws java.sql.SQLException { var t = r.getTimestamp(c); return t == null ? null : t.toInstant(); }

  @Override public void insertCount(UUID id, UUID t, UUID o, String number, String scope, UUID cat, boolean blind, UUID by, Instant now) {
    db.sql("INSERT INTO stock_counts(id,tenant_id,outlet_id,count_number,status,scope,category_id,blind,started_by,started_at,created_by) VALUES (:id,:t,:o,:n,'IN_PROGRESS',:s,:c,:b,:by,:a,:by)")
        .param("id", id).param("t", t).param("o", o).param("n", number).param("s", scope).param("c", cat, java.sql.Types.OTHER).param("b", blind).param("by", by).param("a", Timestamp.from(now)).update();
  }
  @Override public int freeze(UUID count, UUID t, UUID o, String scope, UUID cat, List<UUID> items) {
    return db.sql("""
        INSERT INTO stock_count_lines(count_id, stock_item_id, system_qty_base, avg_cost_snapshot)
        SELECT :c, i.id, coalesce(s.on_hand,0), coalesce(s.avg_cost,0) FROM stock_items i LEFT JOIN stock_levels s ON s.stock_item_id=i.id AND s.outlet_id=:o
        WHERE i.tenant_id=:t AND i.track_stock AND i.active
          AND (:s='FULL' OR (:s='CATEGORY' AND i.category_id=:cat) OR (:s='SELECTED' AND i.id = ANY(CAST(:ids AS uuid[]))))""")
        .param("c", count).param("o", o).param("t", t).param("s", scope).param("cat", cat, java.sql.Types.OTHER).param("ids", items.stream().map(UUID::toString).toArray(String[]::new)).update();
  }
  @Override public Optional<Head> head(UUID t, UUID id, boolean lock) {
    return db.sql("SELECT id, outlet_id, count_number, status, scope, blind, started_at, submitted_by, submitted_at, approved_at FROM stock_counts WHERE id=:id AND tenant_id=:t" + (lock ? " FOR UPDATE" : "")).param("id", id).param("t", t)
        .query((r, n) -> new Head(r.getObject(1, UUID.class), r.getObject(2, UUID.class), r.getString(3), r.getString(4), r.getString(5), r.getBoolean(6), ts(r, "started_at"), r.getObject(8, UUID.class), ts(r, "submitted_at"), ts(r, "approved_at"))).optional();
  }
  @Override public List<CountLineView> lines(UUID t, UUID count, UUID o, Instant since) {
    return db.sql("""
        SELECT l.stock_item_id, i.name, i.base_unit_code, c.name AS cat, l.system_qty_base, l.avg_cost_snapshot, l.counted_qty_base, l.variance_qty, l.variance_value, l.note,
               coalesce((SELECT sum(m.quantity_base) FROM stock_movements m WHERE m.outlet_id=:o AND m.stock_item_id=l.stock_item_id AND m.occurred_at > :since AND NOT (m.ref_type='COUNT' AND m.ref_id=:c)),0) AS moved
        FROM stock_count_lines l JOIN stock_items i ON i.id=l.stock_item_id LEFT JOIN stock_categories c ON c.id=i.category_id
        WHERE l.count_id=:c AND i.tenant_id=:t ORDER BY c.name NULLS LAST, i.name""")
        .param("c", count).param("o", o).param("t", t).param("since", Timestamp.from(since))
        .query((r, n) -> new CountLineView(r.getObject(1, UUID.class), r.getString(2), r.getString(3), r.getString(4), r.getBigDecimal(5), r.getBigDecimal(6), r.getBigDecimal(7), r.getBigDecimal(8), r.getBigDecimal(9), r.getBigDecimal("moved"), r.getString("note"))).list();
  }
  @Override public List<CountRow> counts(UUID t, UUID o, int limit) {
    return db.sql("""
        SELECT s.id, s.count_number, s.status, s.scope, s.blind, s.started_at, (SELECT count(*) FROM stock_count_lines l WHERE l.count_id=s.id), (SELECT count(*) FROM stock_count_lines l WHERE l.count_id=s.id AND l.counted_qty_base IS NOT NULL),
               coalesce((SELECT sum(l.variance_value) FROM stock_count_lines l WHERE l.count_id=s.id),0)
        FROM stock_counts s WHERE s.tenant_id=:t AND s.outlet_id=:o ORDER BY s.started_at DESC LIMIT :l""").param("t", t).param("o", o).param("l", limit)
        .query((r, n) -> new CountRow(r.getObject(1, UUID.class), r.getString(2), r.getString(3), r.getString(4), r.getBoolean(5), ts(r, "started_at"), r.getInt(7), r.getInt(8), r.getBigDecimal(9))).list();
  }
  @Override public int setCounted(UUID count, UUID item, BigDecimal q, String note) {
    return db.sql("UPDATE stock_count_lines SET counted_qty_base=:q, note=:n WHERE count_id=:c AND stock_item_id=:i").param("q", q, java.sql.Types.NUMERIC).param("n", note, java.sql.Types.VARCHAR).param("c", count).param("i", item).update();
  }
  @Override public void markSubmitted(UUID id, UUID by, Instant at) { db.sql("UPDATE stock_counts SET status='SUBMITTED', submitted_by=:b, submitted_at=:a WHERE id=:id").param("b", by).param("a", Timestamp.from(at)).param("id", id).update(); }
  @Override public void markApproved(UUID id, UUID by, Instant at) { db.sql("UPDATE stock_counts SET status='APPROVED', approved_by=:b, approved_at=:a WHERE id=:id").param("b", by).param("a", Timestamp.from(at)).param("id", id).update(); }
  @Override public void markCancelled(UUID id) { db.sql("UPDATE stock_counts SET status='CANCELLED' WHERE id=:id").param("id", id).update(); }
  @Override public boolean categoryExists(UUID t, UUID id) { return db.sql("SELECT EXISTS (SELECT 1 FROM stock_categories WHERE id=:i AND tenant_id=:t)").param("i", id).param("t", t).query(Boolean.class).single(); }

  @Override public List<WastageRow> wastage(UUID t, UUID o, LocalDate from, LocalDate to) {
    return db.sql("SELECT m.reason_code, i.name, i.base_unit_code, -sum(m.quantity_base), -sum(round(m.quantity_base*m.unit_cost,2)) FROM stock_movements m JOIN stock_items i ON i.id=m.stock_item_id WHERE m.tenant_id=:t AND m.outlet_id=:o AND m.kind='WASTAGE' AND m.business_date BETWEEN :f AND :e GROUP BY m.reason_code, i.name, i.base_unit_code ORDER BY 5 DESC, i.name LIMIT 1000")
        .param("t", t).param("o", o).param("f", java.sql.Date.valueOf(from)).param("e", java.sql.Date.valueOf(to)).query((r, n) -> new WastageRow(r.getString(1), r.getString(2), r.getString(3), r.getBigDecimal(4), r.getBigDecimal(5))).list();
  }
  @Override public List<PurchaseRow> purchases(UUID t, UUID o, LocalDate from, LocalDate to) {
    return db.sql("SELECT g.grn_number, v.name, g.invoice_number, g.invoice_date, g.status, g.subtotal, g.tax_total, g.total_amount FROM goods_receipts g JOIN vendors v ON v.id=g.vendor_id WHERE g.tenant_id=:t AND g.outlet_id=:o AND g.status<>'DRAFT' AND g.invoice_date BETWEEN :f AND :e ORDER BY g.invoice_date DESC, g.grn_number LIMIT 2000")
        .param("t", t).param("o", o).param("f", java.sql.Date.valueOf(from)).param("e", java.sql.Date.valueOf(to)).query((r, n) -> new PurchaseRow(r.getString(1), r.getString(2), r.getString(3), r.getObject(4, LocalDate.class), r.getString(5), r.getBigDecimal(6), r.getBigDecimal(7), r.getBigDecimal(8))).list();
  }
  @Override public List<ConsumptionRow> consumption(UUID t, UUID o, LocalDate from, LocalDate to) {
    return db.sql("SELECT i.name, i.base_unit_code, -sum(m.quantity_base), -sum(round(m.quantity_base*m.unit_cost,2)) FROM stock_movements m JOIN stock_items i ON i.id=m.stock_item_id WHERE m.tenant_id=:t AND m.outlet_id=:o AND m.kind IN ('SALE','SALE_REVERSAL') AND m.business_date BETWEEN :f AND :e GROUP BY i.name, i.base_unit_code ORDER BY 4 DESC, i.name LIMIT 2000")
        .param("t", t).param("o", o).param("f", java.sql.Date.valueOf(from)).param("e", java.sql.Date.valueOf(to)).query((r, n) -> new ConsumptionRow(r.getString(1), r.getString(2), r.getBigDecimal(3), r.getBigDecimal(4))).list();
  }
  @Override public List<DeadStockRow> deadStock(UUID t, UUID o, int days, Instant now) {
    return db.sql("""
        SELECT i.name, i.base_unit_code, s.on_hand, round(s.on_hand * s.avg_cost, 2), (SELECT max(m.occurred_at) FROM stock_movements m WHERE m.outlet_id=:o AND m.stock_item_id=i.id AND m.quantity_base < 0) AS last_out
        FROM stock_levels s JOIN stock_items i ON i.id=s.stock_item_id
        WHERE i.tenant_id=:t AND s.outlet_id=:o AND s.on_hand > 0 AND i.active
          AND NOT EXISTS (SELECT 1 FROM stock_movements m WHERE m.outlet_id=:o AND m.stock_item_id=i.id AND m.quantity_base < 0 AND m.occurred_at > :cut)
        ORDER BY 4 DESC, i.name LIMIT 1000""").param("t", t).param("o", o).param("cut", Timestamp.from(now.minus(java.time.Duration.ofDays(days))))
        .query((r, n) -> new DeadStockRow(r.getString(1), r.getString(2), r.getBigDecimal(3), r.getBigDecimal(4), ts(r, "last_out"))).list();
  }
}
