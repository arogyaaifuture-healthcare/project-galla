package app.galla.alerts;

import app.galla.alerts.AlertsDtos.LogRow;
import app.galla.alerts.AlertsDtos.Settings;
import app.galla.alerts.AlertsDtos.SettingsIn;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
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
class JdbcAlertsRepository implements AlertsRepository {
  private final JdbcClient db; private final ObjectMapper om;
  JdbcAlertsRepository(JdbcClient db, ObjectMapper om) { this.db = db; this.om = om; }
  private static Timestamp ts(Instant i) { return Timestamp.from(i); }
  private static Instant inst(java.sql.ResultSet r, String c) throws java.sql.SQLException { var t = r.getTimestamp(c); return t == null ? null : t.toInstant(); }

  @Override public boolean outletExists(UUID t, UUID o) { return db.sql("SELECT count(*) FROM outlets WHERE tenant_id=:t AND id=:o").param("t", t).param("o", o).query(Integer.class).single() > 0; }
  @Override public Optional<OutletFacts> outletFacts(UUID t, UUID o) {
    return db.sql("SELECT name, currency_symbol FROM outlets WHERE tenant_id=:t AND id=:o").param("t", t).param("o", o).query((r, n) -> new OutletFacts(r.getString("name"), r.getString("currency_symbol"))).optional();
  }
  @Override public Settings settings(UUID t, UUID o) {
    return db.sql("SELECT * FROM owner_alert_settings WHERE tenant_id=:t AND outlet_id=:o").param("t", t).param("o", o).query((r, n) -> new Settings(r.getBoolean("alerts_enabled"), r.getBoolean("digest_enabled"), r.getInt("digest_hour"),
        r.getBoolean("void_enabled"), r.getBigDecimal("void_amount"), r.getBoolean("discount_enabled"), r.getBigDecimal("discount_percent"), r.getBoolean("refund_enabled"), r.getBigDecimal("refund_amount"),
        r.getBoolean("cash_enabled"), r.getBigDecimal("cash_difference"))).optional()
        .orElseGet(() -> new Settings(false, false, 23, true, new BigDecimal("500"), true, new BigDecimal("25"), true, new BigDecimal("500"), true, new BigDecimal("100")));
  }
  @Override public void saveSettings(UUID t, UUID user, UUID o, SettingsIn in) {
    db.sql("""
        INSERT INTO owner_alert_settings(tenant_id,outlet_id,alerts_enabled,digest_enabled,digest_hour,void_enabled,void_amount,discount_enabled,discount_percent,refund_enabled,refund_amount,cash_enabled,cash_difference,updated_by,updated_at)
        VALUES (:t,:o,:ae,:de,:dh,:ve,:va,:se,:sp,:re,:ra,:ce,:cd,:u,now())
        ON CONFLICT (tenant_id,outlet_id) DO UPDATE SET alerts_enabled=:ae,digest_enabled=:de,digest_hour=:dh,void_enabled=:ve,void_amount=:va,discount_enabled=:se,discount_percent=:sp,
          refund_enabled=:re,refund_amount=:ra,cash_enabled=:ce,cash_difference=:cd,updated_by=:u,updated_at=now()""")
        .param("t", t).param("o", o).param("ae", in.alertsEnabled()).param("de", in.digestEnabled()).param("dh", in.digestHour()).param("ve", in.voidEnabled()).param("va", in.voidAmount())
        .param("se", in.discountEnabled()).param("sp", in.discountPercent()).param("re", in.refundEnabled()).param("ra", in.refundAmount()).param("ce", in.cashEnabled()).param("cd", in.cashDifference()).param("u", user).update();
  }
  @Override public String countryOf(UUID t) { return db.sql("SELECT coalesce(min(country_code),'IN') FROM outlets WHERE tenant_id=:t").param("t", t).query(String.class).single(); }

  private static final String PEOPLE = """
      SELECT u.id, u.full_name, u.role, u.email, u.phone, r.user_id IS NOT NULL AS configured, coalesce(r.email_on,false) AS email_on, coalesce(r.whatsapp_on,false) AS whatsapp_on, r.whatsapp_consent_at, r.whatsapp_phone
      FROM users u LEFT JOIN owner_alert_recipients r ON r.tenant_id=u.tenant_id AND r.user_id=u.id
      WHERE u.tenant_id=:t AND u.status='ACTIVE' AND u.role IN ('OWNER','MANAGER')""";
  private Person person(java.sql.ResultSet r) throws java.sql.SQLException {
    return new Person(r.getObject("id", UUID.class), r.getString("full_name"), r.getString("role"), r.getString("email"), r.getString("phone"), r.getBoolean("email_on"), r.getBoolean("whatsapp_on"), inst(r, "whatsapp_consent_at"), r.getString("whatsapp_phone"), r.getBoolean("configured"));
  }
  @Override public List<Person> people(UUID t) { return db.sql(PEOPLE + " ORDER BY (u.role='OWNER') DESC, u.full_name").param("t", t).query((r, n) -> person(r)).list(); }
  @Override public Optional<Person> person(UUID t, UUID user) { return db.sql(PEOPLE + " AND u.id=:u").param("t", t).param("u", user).query((r, n) -> person(r)).optional(); }
  @Override public void replaceRecipients(UUID t, List<RecipientRow> rows) {
    db.sql("DELETE FROM owner_alert_recipients WHERE tenant_id=:t").param("t", t).update();
    for (var x : rows) db.sql("INSERT INTO owner_alert_recipients(tenant_id,user_id,email_on,whatsapp_on,whatsapp_consent_at,whatsapp_phone) VALUES (:t,:u,:e,:w,:c,:p)")
        .param("t", t).param("u", x.userId()).param("e", x.emailOn()).param("w", x.whatsappOn()).param("c", x.consentAt() == null ? null : ts(x.consentAt())).param("p", x.phone()).update();
  }

  @Override public boolean logIfNew(UUID t, UUID o, String kind, String key, String summary) {
    return db.sql("INSERT INTO owner_alert_log(tenant_id,outlet_id,kind,dedupe_key,summary) VALUES (:t,:o,:k,:d,:s) ON CONFLICT (dedupe_key) DO NOTHING")
        .param("t", t).param("o", o).param("k", kind).param("d", key).param("s", summary).update() > 0;
  }
  @Override public int logCount(UUID t, String kind, Instant since) {
    return db.sql("SELECT count(*) FROM owner_alert_log WHERE tenant_id=:t AND kind=:k AND created_at >= :s").param("t", t).param("k", kind).param("s", ts(since)).query(Integer.class).single();
  }
  @Override public List<LogRow> recentLog(UUID t, int limit) {
    return db.sql("SELECT kind, summary, created_at FROM owner_alert_log WHERE tenant_id=:t ORDER BY created_at DESC LIMIT :n").param("t", t).param("n", limit)
        .query((r, n) -> new LogRow(r.getString("kind"), r.getString("summary"), inst(r, "created_at").toString())).list();
  }

  private static final String EV_HEAD = "SELECT x.tenant_id, x.outlet_id, x.kind, x.key, x.summary FROM (";
  @Override public List<Event> newEvents(Instant since) {
    var sql = EV_HEAD + """
        SELECT b.tenant_id, b.outlet_id, 'VOID' AS kind, 'void:' || b.id AS key,
               'Bill ' || b.bill_number || ' for ' || o.currency_symbol || b.grand_total || ' was voided by ' || coalesce(u.full_name,'someone') || '. Reason: ' || left(regexp_replace(coalesce(b.void_reason,'none given'), '\\s+', ' ', 'g'), 80) AS summary
        FROM bills b JOIN outlets o ON o.id=b.outlet_id JOIN owner_alert_settings s ON s.tenant_id=b.tenant_id AND s.outlet_id=b.outlet_id LEFT JOIN users u ON u.id=b.voided_by
        WHERE b.status='VOID' AND b.voided_at >= :s AND s.alerts_enabled AND s.void_enabled AND b.grand_total > 0 AND b.grand_total >= s.void_amount
        UNION ALL
        SELECT b.tenant_id, b.outlet_id, 'DISCOUNT', 'disc:' || b.id,
               'Bill ' || b.bill_number || ' has a discount of ' || o.currency_symbol || b.discount_total || ' (' || round(b.discount_total * 100 / b.subtotal) || '% of ' || o.currency_symbol || b.subtotal || '). Reason: ' || left(regexp_replace(coalesce(b.discount_reason,'none given'), '\\s+', ' ', 'g'), 80)
        FROM bills b JOIN outlets o ON o.id=b.outlet_id JOIN owner_alert_settings s ON s.tenant_id=b.tenant_id AND s.outlet_id=b.outlet_id
        WHERE b.status <> 'VOID' AND b.generated_at >= :s AND s.alerts_enabled AND s.discount_enabled AND b.subtotal > 0 AND b.discount_total > 0 AND b.discount_total * 100 >= b.subtotal * s.discount_percent
        UNION ALL
        SELECT c.tenant_id, c.outlet_id, 'REFUND', 'refund:' || c.id,
               'Credit note ' || c.cn_number || ' refunded ' || o.currency_symbol || c.grand_total || ' by ' || c.refund_method || '. Reason: ' || left(regexp_replace(c.reason, '\\s+', ' ', 'g'), 80)
        FROM credit_notes c JOIN outlets o ON o.id=c.outlet_id JOIN owner_alert_settings s ON s.tenant_id=c.tenant_id AND s.outlet_id=c.outlet_id
        WHERE c.created_at >= :s AND s.alerts_enabled AND s.refund_enabled AND c.grand_total >= s.refund_amount
        UNION ALL
        SELECT sh.tenant_id, sh.outlet_id, 'CASH', 'cash:' || sh.id,
               'Cash drawer of ' || u.full_name || ' is ' || CASE WHEN sh.variance < 0 THEN 'short by ' ELSE 'over by ' END || o.currency_symbol || abs(sh.variance) || ' at shift close (counted ' || o.currency_symbol || sh.counted_cash || ', expected ' || o.currency_symbol || sh.expected_cash || ').'
        FROM cashier_shifts sh JOIN outlets o ON o.id=sh.outlet_id JOIN users u ON u.id=sh.cashier_id JOIN owner_alert_settings s ON s.tenant_id=sh.tenant_id AND s.outlet_id=sh.outlet_id
        WHERE sh.status='CLOSED' AND sh.closed_at >= :s AND s.alerts_enabled AND s.cash_enabled AND sh.variance <> 0 AND abs(sh.variance) >= s.cash_difference
        UNION ALL
        SELECT w.tenant_id, w.outlet_id, 'OWN_WAIT', 'ownwait:' || w.id,
               'Your own-link order from ' || left(w.customer_name, 30) || ' (' || lower(w.order_type) || ', about ' || o.currency_symbol || w.estimate || ') has been waiting more than 5 minutes. Open Online orders to accept or turn it down.'
        FROM own_site_orders w JOIN outlets o ON o.id=w.outlet_id JOIN owner_alert_settings s ON s.tenant_id=w.tenant_id AND s.outlet_id=w.outlet_id
        WHERE w.status='PENDING' AND s.alerts_enabled AND w.created_at + interval '5 minutes' >= :s AND w.created_at + interval '5 minutes' <= now()
        UNION ALL
        SELECT v.tenant_id, v.outlet_id, 'REPEAT_VOID', 'rvoid:' || v.voided_by || ':' || to_char(v.hr, 'YYYYMMDDHH24'),
               coalesce(u.full_name,'Someone') || ' voided ' || v.n || ' bills within one hour. Open Reports to see them.'
        FROM (SELECT b.tenant_id, b.outlet_id, b.voided_by, date_trunc('hour', b.voided_at) AS hr, count(*) AS n, max(b.voided_at) AS last_at
              FROM bills b WHERE b.status='VOID' AND b.voided_at >= CAST(:s AS timestamptz) - interval '1 hour' AND b.voided_by IS NOT NULL
              GROUP BY b.tenant_id, b.outlet_id, b.voided_by, date_trunc('hour', b.voided_at) HAVING count(*) >= 3) v
        JOIN owner_alert_settings s ON s.tenant_id=v.tenant_id AND s.outlet_id=v.outlet_id LEFT JOIN users u ON u.id=v.voided_by
        WHERE s.alerts_enabled AND s.void_enabled AND v.last_at >= :s
        UNION ALL
        SELECT w.tenant_id, w.outlet_id, 'ONLINE_WAIT', 'onlinewait:' || w.id,
               'A ' || w.provider || ' order has been waiting more than 3 minutes. Open Online orders to accept or turn it down.'
        FROM external_orders w JOIN owner_alert_settings s ON s.tenant_id=w.tenant_id AND s.outlet_id=w.outlet_id
        WHERE w.status IN ('RECEIVED','NEEDS_MAPPING','MAPPED') AND s.alerts_enabled AND w.received_at + interval '3 minutes' >= :s AND w.received_at + interval '3 minutes' <= now() AND w.accept_by > now()
        ) x ORDER BY 1, 3, 4""";
    return db.sql(sql).param("s", ts(since)).query((r, n) -> new Event(r.getObject("tenant_id", UUID.class), r.getObject("outlet_id", UUID.class), r.getString("kind"), r.getString("key"), r.getString("summary"))).list();
  }
  @Override public List<DigestOutlet> digestOutlets() {
    return db.sql("""
        SELECT o.tenant_id, o.id, o.name, o.timezone, o.day_start_hour, s.digest_hour, o.currency_symbol
        FROM owner_alert_settings s JOIN outlets o ON o.id=s.outlet_id AND o.tenant_id=s.tenant_id WHERE s.alerts_enabled AND s.digest_enabled""")
        .query((r, n) -> new DigestOutlet(r.getObject("tenant_id", UUID.class), r.getObject("id", UUID.class), r.getString("name"), r.getString("timezone"), r.getInt("day_start_hour"), r.getInt("digest_hour"), r.getString("currency_symbol"))).list();
  }
  @Override public BigDecimal cashDifference(UUID t, UUID o, LocalDate date) {
    return db.sql("SELECT coalesce(sum(variance),0) FROM cashier_shifts WHERE tenant_id=:t AND outlet_id=:o AND business_date=:d AND status='CLOSED'").param("t", t).param("o", o).param("d", date).query(BigDecimal.class).single();
  }

  @Override public boolean queueWhatsapp(UUID t, UUID user, String kind, String phone, List<String> params, String dedupe) {
    try {
      return db.sql("INSERT INTO owner_alert_sends(tenant_id,user_id,kind,phone,params,dedupe_key) VALUES (:t,:u,:k,:p,CAST(:j AS jsonb),:d) ON CONFLICT (dedupe_key) DO NOTHING")
          .param("t", t).param("u", user).param("k", kind).param("p", phone).param("j", om.writeValueAsString(params)).param("d", dedupe).update() > 0;
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException(e); }
  }
  @Override public List<Due> claimDue(int limit, Instant now) {
    return db.sql("""
        UPDATE owner_alert_sends SET status='SENDING', attempts=attempts+1, next_attempt_at=:lease
        WHERE id IN (SELECT id FROM owner_alert_sends WHERE status IN ('QUEUED','SENDING') AND next_attempt_at <= :now ORDER BY created_at LIMIT :n FOR UPDATE SKIP LOCKED)
        RETURNING id, tenant_id, phone, kind, params::text AS params, attempts""")
        .param("now", ts(now)).param("lease", ts(now.plusSeconds(300))).param("n", limit).query((r, i) -> {
          List<String> p;
          try { p = om.readValue(r.getString("params"), new TypeReference<List<String>>() {}); } catch (java.io.IOException e) { p = List.of(); }
          return new Due(r.getObject("id", UUID.class), r.getObject("tenant_id", UUID.class), r.getString("phone"), r.getString("kind"), p, r.getInt("attempts"));
        }).list();
  }
  @Override public void markSent(UUID id, String providerId, Instant now) { db.sql("UPDATE owner_alert_sends SET status='SENT', provider_id=:p, sent_at=:n, last_error=NULL WHERE id=:id").param("p", providerId).param("n", ts(now)).param("id", id).update(); }
  @Override public void markRetry(UUID id, String error, Instant next) { db.sql("UPDATE owner_alert_sends SET status='QUEUED', last_error=:e, next_attempt_at=:n WHERE id=:id").param("e", trim(error)).param("n", ts(next)).param("id", id).update(); }
  @Override public void markFailed(UUID id, String error) { db.sql("UPDATE owner_alert_sends SET status='FAILED', last_error=:e WHERE id=:id").param("e", trim(error)).param("id", id).update(); }
  private static String trim(String s) { return s == null ? null : s.length() > 300 ? s.substring(0, 300) : s; }
}
