package app.galla.kitchen;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcKitchenRepository implements KitchenRepository {
  private final JdbcClient db;
  JdbcKitchenRepository(JdbcClient db) { this.db = db; }

  @Override public boolean outletExists(UUID t, UUID o) { return db.sql("SELECT EXISTS (SELECT 1 FROM outlets WHERE tenant_id = :t AND id = :o)").param("t", t).param("o", o).query(Boolean.class).single(); }

  @Override public List<Row> activeRows(UUID t, UUID o) {
    return db.sql("""
        SELECT k.id AS kot_id, k.kot_no, k.created_at AS sent_at, k.station_id, ks.name AS station_name, coalesce(ks.sla_warn_minutes, 10) AS warn_m, coalesce(ks.sla_late_minutes, 20) AS late_m,
               od.id AS order_id, od.order_no, od.order_type, dt.name AS table_name, i.id AS item_id, i.name_snapshot, i.quantity, i.notes, i.kitchen_status
        FROM kots k
        JOIN orders od ON od.id = k.order_id
        JOIN order_items i ON i.kot_id = k.id AND i.status = 'ACTIVE' AND i.combo_role <> 'HEADER'
        LEFT JOIN kitchen_stations ks ON ks.id = k.station_id
        LEFT JOIN dining_tables dt ON dt.id = od.table_id
        WHERE k.tenant_id = :t AND k.outlet_id = :o AND k.status = 'SENT' AND od.status IN ('OPEN', 'BILLED') AND (i.kitchen_status <> 'SERVED' OR i.served_at > now() - interval '15 minutes')
        ORDER BY k.created_at, k.kot_no, i.created_at, i.id""").param("t", t).param("o", o)
        .query((r, n) -> new Row(r.getObject("kot_id", UUID.class), r.getInt("kot_no"), r.getTimestamp("sent_at").toInstant(), r.getObject("station_id", UUID.class), r.getString("station_name"),
            r.getInt("warn_m"), r.getInt("late_m"), r.getObject("order_id", UUID.class), r.getInt("order_no"), r.getString("order_type"), r.getString("table_name"),
            r.getObject("item_id", UUID.class), r.getString("name_snapshot"), r.getBigDecimal("quantity").stripTrailingZeros().toPlainString(), r.getString("notes"), r.getString("kitchen_status"))).list();
  }

  private static final org.springframework.jdbc.core.RowMapper<ItemRef> REF = (r, i) -> new ItemRef(r.getObject("id", UUID.class), r.getObject("kot_id", UUID.class), r.getString("status"), r.getString("kitchen_status"));
  @Override public java.util.Optional<ItemRef> item(UUID t, UUID id) { return db.sql("SELECT id, kot_id, status, kitchen_status FROM order_items WHERE tenant_id=:t AND id=:id").param("t", t).param("id", id).query(REF).optional(); }
  @Override public List<ItemRef> kotItems(UUID t, UUID kot) { return db.sql("SELECT id, kot_id, status, kitchen_status FROM order_items WHERE tenant_id=:t AND kot_id=:k AND status='ACTIVE' AND combo_role<>'HEADER' ORDER BY created_at, id").param("t", t).param("k", kot).query(REF).list(); }
  @Override public boolean setStatus(UUID t, UUID id, String from, String to, java.time.Instant now) {
    return db.sql("""
        UPDATE order_items SET kitchen_status=:to,
          preparing_at = CASE WHEN :to='PREPARING' THEN CAST(:now AS timestamptz) WHEN :to='NEW' THEN NULL ELSE preparing_at END,
          ready_at = CASE WHEN :to='READY' THEN CAST(:now AS timestamptz) WHEN :to IN ('NEW','PREPARING') THEN NULL ELSE ready_at END,
          served_at = CASE WHEN :to='SERVED' THEN CAST(:now AS timestamptz) ELSE NULL END
        WHERE tenant_id=:t AND id=:id AND kitchen_status=:from AND status='ACTIVE' AND kot_id IS NOT NULL""")
        .param("to", to).param("now", java.sql.Timestamp.from(now)).param("t", t).param("id", id).param("from", from).update() == 1;
  }

  @Override public Map<UUID, List<String>> modifiers(UUID t, Collection<UUID> itemIds) {
    var out = new HashMap<UUID, List<String>>();
    if (itemIds.isEmpty()) return out;
    db.sql("SELECT m.order_item_id, m.name_snapshot FROM order_item_modifiers m JOIN order_items i ON i.id = m.order_item_id WHERE i.tenant_id = :t AND m.order_item_id IN (:ids) ORDER BY m.name_snapshot")
        .param("t", t).param("ids", itemIds).query((r, n) -> Map.entry(r.getObject("order_item_id", UUID.class), r.getString("name_snapshot"))).list()
        .forEach(e -> out.computeIfAbsent(e.getKey(), k -> new java.util.ArrayList<>()).add(e.getValue()));
    return out;
  }
}
