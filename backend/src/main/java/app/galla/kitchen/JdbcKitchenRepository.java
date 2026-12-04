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
               od.id AS order_id, od.order_no, od.order_type, dt.name AS table_name, i.id AS item_id, i.name_snapshot, i.quantity, i.notes
        FROM kots k
        JOIN orders od ON od.id = k.order_id
        JOIN order_items i ON i.kot_id = k.id AND i.status = 'ACTIVE'
        LEFT JOIN kitchen_stations ks ON ks.id = k.station_id
        LEFT JOIN dining_tables dt ON dt.id = od.table_id
        WHERE k.tenant_id = :t AND k.outlet_id = :o AND k.status = 'SENT' AND od.status IN ('OPEN', 'BILLED')
        ORDER BY k.created_at, k.kot_no, i.created_at, i.id""").param("t", t).param("o", o)
        .query((r, n) -> new Row(r.getObject("kot_id", UUID.class), r.getInt("kot_no"), r.getTimestamp("sent_at").toInstant(), r.getObject("station_id", UUID.class), r.getString("station_name"),
            r.getInt("warn_m"), r.getInt("late_m"), r.getObject("order_id", UUID.class), r.getInt("order_no"), r.getString("order_type"), r.getString("table_name"),
            r.getObject("item_id", UUID.class), r.getString("name_snapshot"), r.getBigDecimal("quantity").stripTrailingZeros().toPlainString(), r.getString("notes"))).list();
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
