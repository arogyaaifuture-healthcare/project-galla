package app.galla.inventory;

import app.galla.inventory.InventoryRepository.Level;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcConsumptionRepository implements ConsumptionRepository {
  private final JdbcClient db;
  JdbcConsumptionRepository(JdbcClient db) { this.db = db; }

  @Override public Optional<BillFacts> bill(UUID bill) {
    return db.sql("SELECT b.tenant_id, b.outlet_id, b.status, o.business_date, b.generated_at FROM bills b JOIN orders o ON o.id=b.order_id WHERE b.id=:b").param("b", bill)
        .query((r, n) -> new BillFacts(r.getObject(1, UUID.class), r.getObject(2, UUID.class), r.getString(3), r.getDate(4).toLocalDate(), r.getTimestamp(5).toInstant())).optional();
  }
  private static final String LINE = "SELECT l.id, l.quantity, l.taxable_amount, oi.menu_item_id, oi.variant_id, l.order_item_id FROM bill_lines l JOIN order_items oi ON oi.id=l.order_item_id WHERE l.line_type='ITEM' AND l.active AND ";
  private List<BillLine> lines(String where, UUID id) {
    record Raw(UUID id, BigDecimal q, BigDecimal net, UUID item, UUID variant, UUID oi) {}
    var raw = db.sql(LINE + where + " ORDER BY l.line_no").param("x", id)
        .query((r, n) -> new Raw(r.getObject(1, UUID.class), r.getBigDecimal(2), r.getBigDecimal(3), r.getObject(4, UUID.class), r.getObject(5, UUID.class), r.getObject(6, UUID.class))).list();
    if (raw.isEmpty()) return List.of();
    var mods = new HashMap<UUID, List<UUID>>();
    db.sql("SELECT order_item_id, modifier_id FROM order_item_modifiers WHERE modifier_id IS NOT NULL AND order_item_id IN (SELECT oi.id FROM bill_lines l JOIN order_items oi ON oi.id=l.order_item_id WHERE l.line_type='ITEM' AND l.active AND " + where + ")")
        .param("x", id).query((r, n) -> { mods.computeIfAbsent(r.getObject(1, UUID.class), k -> new ArrayList<>()).add(r.getObject(2, UUID.class)); return 0; }).list();
    return raw.stream().map(x -> new BillLine(x.id(), x.q(), x.net(), x.item(), x.variant(), mods.getOrDefault(x.oi(), List.of()))).toList();
  }
  @Override public List<BillLine> billLines(UUID bill) { return lines("l.bill_id=:x", bill); }
  @Override public Optional<BillLine> billLine(UUID id) { return lines("l.id=:x", id).stream().findFirst(); }

  @Override public Optional<Existing> consumption(UUID bill) {
    return db.sql("SELECT id, status FROM stock_consumptions WHERE bill_id=:b").param("b", bill).query((r, n) -> new Existing(r.getObject(1, UUID.class), r.getString(2))).optional();
  }
  @Override public UUID createConsumption(UUID t, UUID o, UUID bill, LocalDate date, String source, BigDecimal covered, BigDecimal uncovered, Instant at) {
    return db.sql("INSERT INTO stock_consumptions(tenant_id,outlet_id,bill_id,business_date,source,covered_net_amount,uncovered_net_amount,consumed_at) VALUES (:t,:o,:b,:d,:s,:c,:u,:a) ON CONFLICT (bill_id) DO NOTHING RETURNING id")
        .param("t", t).param("o", o).param("b", bill).param("d", java.sql.Date.valueOf(date)).param("s", source).param("c", covered).param("u", uncovered).param("a", Timestamp.from(at)).query(UUID.class).optional().orElse(null);
  }
  @Override public void addSkip(UUID c, Skip s) {
    db.sql("INSERT INTO stock_consumption_skips(consumption_id,menu_item_id,variant_id,quantity,line_net_amount,reason) VALUES (:c,:m,:v,:q,:n,:r)")
        .param("c", c).param("m", s.menuItemId()).param("v", s.variantId(), java.sql.Types.OTHER).param("q", s.quantity()).param("n", s.net()).param("r", s.reason()).update();
  }
  @Override public Level lockLevel(UUID t, UUID o, UUID item) {
    db.sql("INSERT INTO stock_levels(outlet_id, stock_item_id, tenant_id) VALUES (:o,:i,:t) ON CONFLICT DO NOTHING").param("o", o).param("i", item).param("t", t).update();
    return db.sql("SELECT on_hand, avg_cost, avg_cost_known, last_purchase_cost FROM stock_levels WHERE outlet_id=:o AND stock_item_id=:i FOR UPDATE").param("o", o).param("i", item)
        .query((r, n) -> new Level(r.getBigDecimal(1), r.getBigDecimal(2), r.getBoolean(3), r.getBigDecimal(4))).single();
  }
  @Override public boolean isTracked(UUID t, UUID item) {
    return db.sql("SELECT coalesce((SELECT track_stock AND active FROM stock_items WHERE id=:i AND tenant_id=:t), false)").param("i", item).param("t", t).query(Boolean.class).single();
  }
  @Override public void sale(UUID t, UUID o, UUID item, BigDecimal q, BigDecimal cost, String basis, Instant at, LocalDate date, UUID consumption, UUID bill, String dedupe) {
    db.sql("INSERT INTO stock_movements(tenant_id,outlet_id,stock_item_id,kind,quantity_base,unit_cost,cost_basis,occurred_at,business_date,ref_type,ref_id,consumption_id,dedupe_key) VALUES (:t,:o,:i,'SALE',:q,:c,:b,:a,:d,'BILL',:r,:k,:dk)")
        .param("t", t).param("o", o).param("i", item).param("q", q).param("c", cost).param("b", basis).param("a", Timestamp.from(at)).param("d", java.sql.Date.valueOf(date)).param("r", bill).param("k", consumption).param("dk", dedupe).update();
  }
  @Override public void reversal(UUID t, UUID o, UUID item, BigDecimal q, BigDecimal cost, Instant at, LocalDate date, UUID reverses, String refType, UUID refId, String dedupe) {
    db.sql("INSERT INTO stock_movements(tenant_id,outlet_id,stock_item_id,kind,quantity_base,unit_cost,cost_basis,occurred_at,business_date,ref_type,ref_id,reverses_movement_id,dedupe_key) VALUES (:t,:o,:i,'SALE_REVERSAL',:q,:c,'REVERSAL',:a,:d,:rt,:r,:v,:dk)")
        .param("t", t).param("o", o).param("i", item).param("q", q).param("c", cost).param("a", Timestamp.from(at)).param("d", java.sql.Date.valueOf(date)).param("rt", refType).param("r", refId).param("v", reverses).param("dk", dedupe).update();
  }
  @Override public List<Sale> sales(UUID consumption) {
    return db.sql("SELECT m.id, m.stock_item_id, -m.quantity_base, m.unit_cost, coalesce((SELECT sum(r.quantity_base) FROM stock_movements r WHERE r.reverses_movement_id=m.id AND r.kind='SALE_REVERSAL'),0) FROM stock_movements m WHERE m.consumption_id=:c AND m.kind='SALE' ORDER BY m.stock_item_id")
        .param("c", consumption).query((r, n) -> new Sale(r.getObject(1, UUID.class), r.getObject(2, UUID.class), r.getBigDecimal(3), r.getBigDecimal(4), r.getBigDecimal(5))).list();
  }
  @Override public void setStatus(UUID c, String s) { db.sql("UPDATE stock_consumptions SET status=:s WHERE id=:c").param("s", s).param("c", c).update(); }
  @Override public Map<UUID, BigDecimal> restockLines(UUID note) {
    var m = new LinkedHashMap<UUID, BigDecimal>();
    db.sql("SELECT bill_line_id, sum(quantity) FROM credit_note_lines WHERE credit_note_id=:n AND restock GROUP BY bill_line_id").param("n", note).query((r, n) -> m.put(r.getObject(1, UUID.class), r.getBigDecimal(2))).list();
    return m;
  }
  @Override public List<UUID> paidBillsWithoutConsumption(UUID t, UUID o, int limit) {
    return db.sql("SELECT b.id FROM bills b WHERE b.tenant_id=:t AND b.outlet_id=:o AND b.status='PAID' AND NOT EXISTS (SELECT 1 FROM stock_consumptions c WHERE c.bill_id=b.id) AND b.paid_at > now() - interval '3 days' ORDER BY b.paid_at LIMIT :l")
        .param("t", t).param("o", o).param("l", limit).query(UUID.class).list();
  }
}
