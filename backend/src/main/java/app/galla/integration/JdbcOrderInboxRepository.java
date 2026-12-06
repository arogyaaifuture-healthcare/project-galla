package app.galla.integration;
import app.galla.integration.InboxDtos.EventView;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcOrderInboxRepository implements OrderInboxRepository {
  private static final String ORDER_COLS = "o.id, o.tenant_id, o.outlet_id, o.integration_account_id, o.provider, a.display_name, o.external_order_id, o.status, o.payload::text AS payload, o.received_at, "
      + "o.accept_by, o.accepted_at, o.auto_accepted, o.reject_reason, o.cancel_reason, o.order_id, o.payment_mode, o.provider_order_total, o.version";
  private static final String FROM = " FROM external_orders o JOIN integration_accounts a ON a.id = o.integration_account_id ";
  private final JdbcClient db;
  JdbcOrderInboxRepository(JdbcClient db) { this.db = db; }

  private static Instant at(Timestamp t) { return t == null ? null : t.toInstant(); }
  private static OrderRow row(ResultSet r, int i) throws SQLException {
    return new OrderRow(r.getObject("id", UUID.class), r.getObject("tenant_id", UUID.class), r.getObject("outlet_id", UUID.class), r.getObject("integration_account_id", UUID.class), r.getString("provider"),
        r.getString("display_name"), r.getString("external_order_id"), r.getString("status"), r.getString("payload"), at(r.getTimestamp("received_at")), at(r.getTimestamp("accept_by")),
        at(r.getTimestamp("accepted_at")), r.getBoolean("auto_accepted"), r.getString("reject_reason"), r.getString("cancel_reason"), r.getObject("order_id", UUID.class), r.getString("payment_mode"),
        r.getBigDecimal("provider_order_total"), r.getLong("version"));
  }

  @Override public Optional<String> webhookSecret(UUID accountId) {
    return db.sql("SELECT webhook_secret_encrypted FROM integration_accounts WHERE id=:a AND webhook_secret_encrypted IS NOT NULL").param("a", accountId).query(String.class).optional();
  }
  @Override public void markSeen(UUID accountId, Instant now) {
    db.sql("UPDATE integration_accounts SET last_sync_at=:n, last_error=NULL, status=CASE WHEN status IN ('PENDING','ERROR') THEN 'CONNECTED' ELSE status END WHERE id=:a").param("n", Timestamp.from(now)).param("a", accountId).update();
  }
  @Override public Optional<AccountRef> account(UUID id) {
    return db.sql("SELECT id, tenant_id, outlet_id, provider, display_name, status, auto_accept, accept_sla_seconds, store_open FROM integration_accounts WHERE id=:i").param("i", id)
        .query((r, n) -> new AccountRef(r.getObject("id", UUID.class), r.getObject("tenant_id", UUID.class), r.getObject("outlet_id", UUID.class), r.getString("provider"), r.getString("display_name"),
            r.getString("status"), r.getBoolean("auto_accept"), r.getInt("accept_sla_seconds"), r.getBoolean("store_open"))).optional();
  }
  @Override public boolean outletBelongsToTenant(UUID t, UUID o) {
    return !db.sql("SELECT 1 FROM outlets WHERE id=:o AND tenant_id=:t").param("o", o).param("t", t).query().listOfRows().isEmpty();
  }
  @Override public Optional<UUID> insertOrder(AccountRef a, String extId, String payloadJson, Instant now, Instant acceptBy, String paymentMode, BigDecimal total) {
    return db.sql("INSERT INTO external_orders (tenant_id, outlet_id, integration_account_id, provider, external_order_id, payload, received_at, accept_by, payment_mode, provider_order_total) "
        + "VALUES (:t,:o,:a,:p,:e,CAST(:pl AS jsonb),:r,:ab,:pm,:tot) ON CONFLICT (integration_account_id, external_order_id) DO NOTHING RETURNING id")
        .param("t", a.tenantId()).param("o", a.outletId()).param("a", a.id()).param("p", a.provider()).param("e", extId).param("pl", payloadJson).param("r", Timestamp.from(now)).param("ab", Timestamp.from(acceptBy))
        .param("pm", paymentMode).param("tot", total).query(UUID.class).optional();
  }
  @Override public Optional<OrderRow> byExternal(UUID accountId, String extId) {
    return db.sql("SELECT " + ORDER_COLS + FROM + "WHERE o.integration_account_id=:a AND o.external_order_id=:e").param("a", accountId).param("e", extId).query(JdbcOrderInboxRepository::row).optional();
  }
  @Override public Optional<OrderRow> order(UUID t, UUID id) {
    return db.sql("SELECT " + ORDER_COLS + FROM + "WHERE o.tenant_id=:t AND o.id=:i").param("t", t).param("i", id).query(JdbcOrderInboxRepository::row).optional();
  }
  @Override public List<OrderRow> orders(UUID t, UUID outletId, String status, int limit) {
    return db.sql("SELECT " + ORDER_COLS + FROM + "WHERE o.tenant_id=:t AND (CAST(:o AS uuid) IS NULL OR o.outlet_id=:o) AND (CAST(:s AS text) IS NULL OR o.status=:s) ORDER BY o.received_at DESC, o.id LIMIT :l")
        .param("t", t).param("o", outletId).param("s", status).param("l", limit).query(JdbcOrderInboxRepository::row).list();
  }
  @Override public List<OrderRow> waiting(UUID accountId) {
    return db.sql("SELECT " + ORDER_COLS + FROM + "WHERE o.integration_account_id=:a AND o.status IN ('NEEDS_MAPPING','MAPPED') ORDER BY o.received_at").param("a", accountId).query(JdbcOrderInboxRepository::row).list();
  }
  @Override public boolean move(UUID id, String from, String to, String rejectReason, String cancelReason) {
    return db.sql("UPDATE external_orders SET status=:to, reject_reason=COALESCE(:rr,reject_reason), cancel_reason=COALESCE(:cr,cancel_reason), updated_at=now(), version=version+1 WHERE id=:i AND status=:from")
        .param("to", to).param("rr", rejectReason).param("cr", cancelReason).param("i", id).param("from", from).update() > 0;
  }
  @Override public List<UUID> expireOverdue(UUID t, Instant now) {
    return db.sql("UPDATE external_orders SET status='EXPIRED', updated_at=now(), version=version+1 WHERE tenant_id=:t AND status IN ('RECEIVED','NEEDS_MAPPING','MAPPED') AND accept_by < :n RETURNING id")
        .param("t", t).param("n", Timestamp.from(now)).query(UUID.class).list();
  }
  @Override public boolean addEvent(UUID t, UUID orderId, String direction, String status, String providerEventId, String detailJson, UUID actor) {
    return db.sql("INSERT INTO external_status_events (tenant_id, external_order_id, direction, status, provider_event_id, detail, actor_user_id) VALUES (:t,:o,:d,:s,:p,CAST(:j AS jsonb),:u) "
        + "ON CONFLICT (external_order_id, provider_event_id) WHERE provider_event_id IS NOT NULL DO NOTHING")
        .param("t", t).param("o", orderId).param("d", direction).param("s", status).param("p", providerEventId).param("j", detailJson).param("u", actor).update() > 0;
  }
  @Override public List<EventView> events(UUID t, UUID orderId) {
    return db.sql("SELECT id, direction, status, occurred_at, actor_user_id FROM external_status_events WHERE tenant_id=:t AND external_order_id=:o ORDER BY id").param("t", t).param("o", orderId)
        .query((r, i) -> new EventView(r.getLong("id"), r.getString("direction"), r.getString("status"), at(r.getTimestamp("occurred_at")), r.getObject("actor_user_id", UUID.class))).list();
  }
  @Override public Map<String, Target> targets(UUID accountId, Collection<String> itemIds) {
    var out = new HashMap<String, Target>();
    if (itemIds.isEmpty()) return out;
    db.sql("SELECT external_item_id, external_variant_id, status, menu_item_id, item_variant_id FROM external_item_mappings WHERE integration_account_id=:a AND external_item_id IN (:ids)").param("a", accountId).param("ids", itemIds)
        .query((r, i) -> { out.put(r.getString("external_item_id") + "\u0000" + r.getString("external_variant_id"), new Target(r.getString("status"), r.getObject("menu_item_id", UUID.class), r.getObject("item_variant_id", UUID.class))); return 0; }).list();
    return out;
  }
  @Override public boolean markAccepted(UUID id, UUID orderId, UUID by, boolean auto, Instant now) {
    return db.sql("UPDATE external_orders SET status='ACCEPTED', order_id=:o, accepted_at=:n, accepted_by=:by, auto_accepted=:auto, updated_at=now(), version=version+1 WHERE id=:i AND status='MAPPED'")
        .param("o", orderId).param("n", Timestamp.from(now)).param("by", auto ? null : by).param("auto", auto).param("i", id).update() > 0;
  }
  @Override public Optional<UUID> tenantOwner(UUID t) {
    return db.sql("SELECT id FROM users WHERE tenant_id=:t AND role='OWNER' AND status='ACTIVE' ORDER BY created_at LIMIT 1").param("t", t).query(UUID.class).optional();
  }
  @Override public Map<String, String> mappingStates(UUID accountId, Collection<String> itemIds) {
    var out = new HashMap<String, String>();
    if (itemIds.isEmpty()) return out;
    db.sql("SELECT external_item_id, external_variant_id, status FROM external_item_mappings WHERE integration_account_id=:a AND external_item_id IN (:ids)").param("a", accountId).param("ids", itemIds)
        .query((r, i) -> { out.put(r.getString("external_item_id") + "\u0000" + r.getString("external_variant_id"), r.getString("status")); return 0; }).list();
    return out;
  }
}
