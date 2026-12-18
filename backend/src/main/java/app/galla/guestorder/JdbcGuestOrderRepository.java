package app.galla.guestorder;

import app.galla.guestorder.GuestOrderDtos.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcGuestOrderRepository implements GuestOrderRepository {
  private final JdbcClient db; private final ObjectMapper om;
  JdbcGuestOrderRepository(JdbcClient db, ObjectMapper om) { this.db = db; this.om = om; }

  private static final String CTX = """
      SELECT t.id AS tenant_id, o.id AS outlet_id, d.id AS table_id, d.name AS table_name, d.active, o.name AS outlet_name, t.name AS restaurant, o.qr_ordering_mode
      FROM dining_tables d JOIN outlets o ON o.id = d.outlet_id JOIN tenants t ON t.id = d.tenant_id""";
  private static final RowMapper<TableCtx> CTX_MAP = (r, i) -> new TableCtx(r.getObject("tenant_id", UUID.class), r.getObject("outlet_id", UUID.class), r.getObject("table_id", UUID.class), r.getString("table_name"), r.getBoolean("active"),
      r.getString("outlet_name"), r.getString("restaurant"), r.getString("qr_ordering_mode"));
  @Override public Optional<TableCtx> byToken(String token) { return db.sql(CTX + " WHERE d.qr_token = :k").param("k", token).query(CTX_MAP).optional(); }
  @Override public Optional<TableCtx> byTable(UUID t, UUID table) { return db.sql(CTX + " WHERE d.id = :i AND d.tenant_id = :t").param("i", table).param("t", t).query(CTX_MAP).optional(); }
  @Override public Optional<OpenOrder> openOrder(UUID t, UUID table) {
    return db.sql("SELECT id, status FROM orders WHERE tenant_id=:t AND table_id=:d AND status IN ('OPEN','BILLED') ORDER BY created_at DESC LIMIT 1").param("t", t).param("d", table)
        .query((r, i) -> new OpenOrder(r.getObject("id", UUID.class), r.getString("status"))).optional();
  }
  @Override public int draftCount(UUID t, UUID order) { return db.sql("SELECT count(*) FROM order_items WHERE order_id=:o AND tenant_id=:t AND status='ACTIVE' AND kot_id IS NULL AND combo_role<>'HEADER'").param("o", order).param("t", t).query(Integer.class).single(); }
  @Override public int pendingFor(UUID table) { return db.sql("SELECT count(*) FROM guest_orders WHERE table_id=:d AND status='PENDING'").param("d", table).query(Integer.class).single(); }
  @Override public Optional<UUID> tenantOwner(UUID t) { return db.sql("SELECT id FROM users WHERE tenant_id=:t AND role='OWNER' AND status='ACTIVE' ORDER BY created_at LIMIT 1").param("t", t).query(UUID.class).optional(); }
  @Override public UUID insert(UUID t, UUID o, UUID table, String name, String note, List<LineIn> lines) {
    try {
      return db.sql("INSERT INTO guest_orders(tenant_id,outlet_id,table_id,guest_name,note,lines) VALUES (:t,:o,:d,:n,:note,CAST(:l AS jsonb)) RETURNING id")
          .param("t", t).param("o", o).param("d", table).param("n", name).param("note", note).param("l", om.writeValueAsString(lines)).query(UUID.class).single();
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException(e); }
  }
  private RowMapper<Guest> mapper() {
    return (r, i) -> {
      try {
        return new Guest(r.getObject("id", UUID.class), r.getObject("tenant_id", UUID.class), r.getObject("outlet_id", UUID.class), r.getObject("table_id", UUID.class), r.getString("status"), r.getString("guest_name"), r.getString("note"),
            om.readValue(r.getString("lines"), new TypeReference<List<LineIn>>() {}), r.getTimestamp("created_at").toInstant(), r.getObject("order_id", UUID.class));
      } catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException(e); }
    };
  }
  private static final String COLS = "SELECT id, tenant_id, outlet_id, table_id, status, guest_name, note, lines::text AS lines, created_at, order_id FROM guest_orders WHERE ";
  @Override public Optional<Guest> get(UUID id) { return db.sql(COLS + "id=:i").param("i", id).query(mapper()).optional(); }
  @Override public Optional<Guest> lock(UUID t, UUID id) { return db.sql(COLS + "id=:i AND tenant_id=:t FOR UPDATE").param("i", id).param("t", t).query(mapper()).optional(); }
  @Override public List<Guest> pending(UUID t, UUID o) { return db.sql(COLS + "tenant_id=:t AND outlet_id=:o AND status='PENDING' ORDER BY created_at").param("t", t).param("o", o).query(mapper()).list(); }
  @Override public boolean decide(UUID id, String status, UUID order, UUID by, String reason) {
    return db.sql("UPDATE guest_orders SET status=:s, order_id=:o, decided_by=:b, decided_at=now(), reject_reason=:r WHERE id=:i AND status='PENDING'").param("s", status).param("o", order).param("b", by).param("r", reason).param("i", id).update() == 1;
  }
  @Override public Optional<String> mode(UUID t, UUID o) { return db.sql("SELECT qr_ordering_mode FROM outlets WHERE id=:o AND tenant_id=:t").param("o", o).param("t", t).query(String.class).optional(); }
  @Override public void setMode(UUID t, UUID o, String mode) { db.sql("UPDATE outlets SET qr_ordering_mode=:m WHERE id=:o AND tenant_id=:t").param("m", mode).param("o", o).param("t", t).update(); }
  @Override public List<TableQr> tables(UUID t, UUID o) {
    return db.sql("SELECT id, name, qr_token FROM dining_tables WHERE tenant_id=:t AND outlet_id=:o AND active ORDER BY sort_order, name").param("t", t).param("o", o)
        .query((r, i) -> new TableQr(r.getObject("id", UUID.class), r.getString("name"), r.getString("qr_token"))).list();
  }
  @Override public boolean setToken(UUID t, UUID table, String token) { return db.sql("UPDATE dining_tables SET qr_token=:k WHERE id=:i AND tenant_id=:t").param("k", token).param("i", table).param("t", t).update() == 1; }
  private Map<UUID, String> names(String sql, UUID t, Collection<UUID> ids) {
    var out = new HashMap<UUID, String>();
    if (ids.isEmpty()) return out;
    db.sql(sql).param("t", t).param("ids", ids.toArray(new UUID[0])).query((r, i) -> { out.put(r.getObject(1, UUID.class), r.getString(2)); return 0; }).list();
    return out;
  }
  @Override public Map<UUID, String> itemNames(UUID t, Collection<UUID> ids) { return names("SELECT id, name FROM menu_items WHERE tenant_id=:t AND id = ANY(:ids)", t, ids); }
  @Override public Map<UUID, String> variantNames(UUID t, Collection<UUID> ids) { return names("SELECT id, name FROM item_variants WHERE tenant_id=:t AND id = ANY(:ids)", t, ids); }
}
