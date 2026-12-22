package app.galla.ownsite;

import app.galla.guestorder.GuestOrderDtos.LineIn;
import app.galla.ownsite.OwnSiteDtos.OwnPageView;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcOwnSiteRepository implements OwnSiteRepository {
  private final JdbcClient db; private final ObjectMapper om;
  JdbcOwnSiteRepository(JdbcClient db, ObjectMapper om) { this.db = db; this.om = om; }

  private static final String PAGE_COLS = "p.slug, p.enabled, p.accepts_takeaway, p.accepts_delivery, p.min_order, p.prep_minutes, to_char(p.open_from,'HH24:MI') AS open_from, to_char(p.open_to,'HH24:MI') AS open_to, p.paused, p.message, p.auto_accept";
  private static final RowMapper<OwnPageView> PAGE = (r, i) -> new OwnPageView(r.getString("slug"), r.getBoolean("enabled"), r.getBoolean("accepts_takeaway"), r.getBoolean("accepts_delivery"),
      r.getBigDecimal("min_order").setScale(2).toPlainString(), r.getInt("prep_minutes"), r.getString("open_from"), r.getString("open_to"), r.getBoolean("paused"), r.getString("message"), r.getBoolean("auto_accept"));

  @Override public Optional<Ctx> bySlug(String slug) {
    return db.sql("SELECT t.id AS tenant_id, o.id AS outlet_id, o.name AS outlet_name, t.name AS restaurant, o.timezone, " + PAGE_COLS
        + " FROM ordering_pages p JOIN outlets o ON o.id = p.outlet_id JOIN tenants t ON t.id = p.tenant_id WHERE p.slug = :s").param("s", slug)
        .query((r, i) -> new Ctx(r.getObject("tenant_id", UUID.class), r.getObject("outlet_id", UUID.class), r.getString("outlet_name"), r.getString("restaurant"), r.getString("timezone"), PAGE.mapRow(r, i))).optional();
  }
  @Override public Optional<UUID> ownerUser(UUID t) { return db.sql("SELECT id FROM users WHERE tenant_id=:t AND role='OWNER' AND status='ACTIVE' ORDER BY created_at LIMIT 1").param("t", t).query(UUID.class).optional(); }
  @Override public Optional<OwnPageView> page(UUID t, UUID o) { return db.sql("SELECT " + PAGE_COLS + " FROM ordering_pages p WHERE p.tenant_id=:t AND p.outlet_id=:o").param("t", t).param("o", o).query(PAGE).optional(); }
  @Override public String restaurantName(UUID t, UUID o) { return db.sql("SELECT t.name FROM outlets o JOIN tenants t ON t.id=o.tenant_id WHERE o.id=:o AND o.tenant_id=:t").param("o", o).param("t", t).query(String.class).optional().orElse(null); }
  @Override public boolean slugTaken(String slug, UUID except) { return db.sql("SELECT count(*) FROM ordering_pages WHERE slug=:s AND outlet_id <> :o").param("s", slug).param("o", except).query(Integer.class).single() > 0; }
  @Override public void savePage(UUID t, UUID o, UUID user, OwnPageView p) {
    db.sql("""
        INSERT INTO ordering_pages(outlet_id,tenant_id,slug,enabled,accepts_takeaway,accepts_delivery,min_order,prep_minutes,open_from,open_to,paused,message,auto_accept,updated_by,updated_at)
        VALUES (:o,:t,:slug,:en,:tk,:dl,CAST(:min AS numeric),:prep,CAST(:f AS time),CAST(:to AS time),:pa,:msg,:aa,:u,now())
        ON CONFLICT (outlet_id) DO UPDATE SET slug=:slug, enabled=:en, accepts_takeaway=:tk, accepts_delivery=:dl, min_order=CAST(:min AS numeric), prep_minutes=:prep,
          open_from=CAST(:f AS time), open_to=CAST(:to AS time), paused=:pa, message=:msg, auto_accept=:aa, updated_by=:u, updated_at=now()""")
        .param("o", o).param("t", t).param("slug", p.slug()).param("en", p.enabled()).param("tk", p.acceptsTakeaway()).param("dl", p.acceptsDelivery()).param("min", p.minOrder()).param("prep", p.prepMinutes())
        .param("f", p.openFrom()).param("to", p.openTo()).param("pa", p.paused()).param("msg", p.message()).param("aa", p.autoAccept()).param("u", user).update();
  }
  @Override public int pendingCount(UUID o) { return db.sql("SELECT count(*) FROM own_site_orders WHERE outlet_id=:o AND status='PENDING'").param("o", o).query(Integer.class).single(); }
  @Override public Optional<UUID> byKey(UUID o, String key) { return db.sql("SELECT id FROM own_site_orders WHERE outlet_id=:o AND idem_key=:k").param("o", o).param("k", key).query(UUID.class).optional(); }
  @Override public UUID insert(UUID t, UUID o, String type, String name, String phone, String address, String note, List<LineIn> lines, BigDecimal estimate, String key) {
    try {
      return db.sql("INSERT INTO own_site_orders(tenant_id,outlet_id,order_type,customer_name,customer_phone,address,note,lines,estimate,idem_key) VALUES (:t,:o,:ty,:n,:p,:a,:note,CAST(:l AS jsonb),:e,:k) RETURNING id")
          .param("t", t).param("o", o).param("ty", type).param("n", name).param("p", phone).param("a", address).param("note", note).param("l", om.writeValueAsString(lines)).param("e", estimate).param("k", key).query(UUID.class).single();
    } catch (JsonProcessingException e) { throw new IllegalStateException(e); }
  }
  private RowMapper<Row> mapper() {
    return (r, i) -> {
      try {
        return new Row(r.getObject("id", UUID.class), r.getObject("tenant_id", UUID.class), r.getObject("outlet_id", UUID.class), r.getString("status"), r.getString("order_type"), r.getString("customer_name"), r.getString("customer_phone"),
            r.getString("address"), r.getString("note"), om.readValue(r.getString("lines"), new TypeReference<List<LineIn>>() {}), r.getBigDecimal("estimate"), r.getTimestamp("created_at").toInstant(), r.getObject("order_id", UUID.class));
      } catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    };
  }
  private static final String COLS = "SELECT id, tenant_id, outlet_id, status, order_type, customer_name, customer_phone, address, note, lines::text AS lines, estimate, created_at, order_id FROM own_site_orders WHERE ";
  @Override public Optional<Row> get(UUID id) { return db.sql(COLS + "id=:i").param("i", id).query(mapper()).optional(); }
  @Override public Optional<Row> lock(UUID t, UUID id) { return db.sql(COLS + "id=:i AND tenant_id=:t FOR UPDATE").param("i", id).param("t", t).query(mapper()).optional(); }
  @Override public List<Row> pending(UUID t, UUID o) { return db.sql(COLS + "tenant_id=:t AND outlet_id=:o AND status='PENDING' ORDER BY created_at").param("t", t).param("o", o).query(mapper()).list(); }
  @Override public boolean decide(UUID id, String status, UUID order, UUID by, String reason) {
    return db.sql("UPDATE own_site_orders SET status=:s, order_id=:o, decided_by=:b, decided_at=now(), reject_reason=:r WHERE id=:i AND status='PENDING'").param("s", status).param("o", order).param("b", by).param("r", reason).param("i", id).update() == 1;
  }
  @Override public void stampSource(UUID t, UUID order) { db.sql("UPDATE orders SET order_source='OWN_SITE' WHERE id=:o AND tenant_id=:t AND order_source='DIRECT'").param("o", order).param("t", t).update(); }

  @Override public Progress progress(UUID orderId) {
    return db.sql("""
        SELECT o.status, count(i.id) FILTER (WHERE i.status='ACTIVE') AS active,
               count(i.id) FILTER (WHERE i.status='ACTIVE' AND i.kitchen_status='PREPARING') AS preparing,
               count(i.id) FILTER (WHERE i.status='ACTIVE' AND i.kitchen_status='READY') AS ready,
               count(i.id) FILTER (WHERE i.status='ACTIVE' AND i.kitchen_status='SERVED') AS served,
               (SELECT d.status FROM deliveries d WHERE d.order_id=o.id) AS delivery
        FROM orders o LEFT JOIN order_items i ON i.order_id=o.id WHERE o.id=:id GROUP BY o.id, o.status""").param("id", orderId)
        .query((r, n) -> new Progress(r.getString("status"), r.getInt("active"), r.getInt("preparing"), r.getInt("ready"), r.getInt("served"), r.getString("delivery"))).optional()
        .orElse(new Progress("OPEN", 0, 0, 0, 0, null));
  }
}
