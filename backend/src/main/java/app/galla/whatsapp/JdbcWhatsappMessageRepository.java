package app.galla.whatsapp;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcWhatsappMessageRepository implements WhatsappMessageRepository {
  private final JdbcClient db; private final ObjectMapper om;
  JdbcWhatsappMessageRepository(JdbcClient db, ObjectMapper om) { this.db = db; this.om = om; }
  private String json(Object o) { try { return om.writeValueAsString(o); } catch (Exception e) { throw new IllegalStateException(e); } }
  private static Instant at(java.sql.ResultSet r, String c) throws java.sql.SQLException { var t = r.getTimestamp(c); return t == null ? null : t.toInstant(); }

  @Override public Optional<UUID> enqueue(UUID t, UUID outlet, UUID bill, String phone, List<String> params, UUID user) {
    return db.sql("INSERT INTO whatsapp_bill_sends(tenant_id,outlet_id,bill_id,phone_e164,params,created_by) VALUES (:t,:o,:b,:p,CAST(:j AS jsonb),:u) ON CONFLICT DO NOTHING RETURNING id")
        .param("t", t).param("o", outlet).param("b", bill).param("p", phone).param("j", json(params)).param("u", user).query(UUID.class).optional();
  }
  @Override public List<Due> claimDue(int limit) {
    return db.sql("""
        UPDATE whatsapp_bill_sends m SET status='SENDING', attempts=attempts+1, next_attempt_at=now()+interval '5 minutes', updated_at=now()
        WHERE m.id IN (SELECT id FROM whatsapp_bill_sends WHERE status IN ('QUEUED','SENDING') AND next_attempt_at<=now() ORDER BY next_attempt_at LIMIT :n FOR UPDATE SKIP LOCKED)
        RETURNING m.id, m.tenant_id, m.bill_id, m.phone_e164, m.params::text AS params, m.attempts""").param("n", limit).query((r, i) -> {
      try { return new Due(r.getObject("id", UUID.class), r.getObject("tenant_id", UUID.class), r.getObject("bill_id", UUID.class), r.getString("phone_e164"), om.readValue(r.getString("params"), new TypeReference<List<String>>() {}), r.getInt("attempts")); }
      catch (java.io.IOException e) { throw new java.sql.SQLException(e); }
    }).list();
  }
  @Override public void markSent(UUID id, String providerId, Instant now) {
    db.sql("UPDATE whatsapp_bill_sends SET status='SENT', provider_message_id=:p, sent_at=:n, params='[]'::jsonb, last_error=NULL, updated_at=now() WHERE id=:i").param("p", providerId).param("n", Timestamp.from(now)).param("i", id).update();
  }
  @Override public void markRetry(UUID id, String error, Instant next) {
    db.sql("UPDATE whatsapp_bill_sends SET status='QUEUED', last_error=:e, next_attempt_at=:n, updated_at=now() WHERE id=:i").param("e", cut(error)).param("n", Timestamp.from(next)).param("i", id).update();
  }
  @Override public void markFailed(UUID id, String error) {
    db.sql("UPDATE whatsapp_bill_sends SET status='FAILED', last_error=:e, params='[]'::jsonb, updated_at=now() WHERE id=:i").param("e", cut(error)).param("i", id).update();
  }
  private static String cut(String s) { return s == null ? null : s.length() > 300 ? s.substring(0, 300) : s; }

  @Override public boolean applyStatus(String providerId, String status, String error) {
    int rank = switch (status) { case "SENT" -> 1; case "DELIVERED" -> 2; case "READ" -> 3; default -> 0; };
    if (rank == 0 && !"FAILED".equals(status)) return false;
    return db.sql("""
        UPDATE whatsapp_bill_sends SET status=:s, last_error=CASE WHEN :s='FAILED' THEN :e ELSE last_error END, updated_at=now()
        WHERE provider_message_id=:p AND (:s='FAILED' AND status NOT IN ('DELIVERED','READ')
          OR :r > CASE status WHEN 'SENT' THEN 1 WHEN 'DELIVERED' THEN 2 WHEN 'READ' THEN 3 ELSE 0 END)""")
        .param("s", status).param("e", cut(error)).param("p", providerId).param("r", rank).update() > 0
        || db.sql("SELECT count(*) FROM whatsapp_bill_sends WHERE provider_message_id=:p").param("p", providerId).query(Integer.class).single() > 0;
  }
  @Override public List<Row> forBill(UUID t, UUID bill) {
    return db.sql("SELECT id, status, phone_e164, attempts, last_error, created_at, sent_at FROM whatsapp_bill_sends WHERE tenant_id=:t AND bill_id=:b ORDER BY created_at DESC").param("t", t).param("b", bill)
        .query((r, i) -> new Row(r.getObject("id", UUID.class), r.getString("status"), PhoneNumbers.mask(r.getString("phone_e164")), r.getInt("attempts"), r.getString("last_error"), at(r, "created_at"), at(r, "sent_at"))).list();
  }
  @Override public boolean autoSend(UUID t, UUID o) {
    return db.sql("SELECT whatsapp_auto_send FROM outlets WHERE id=:o AND tenant_id=:t").param("o", o).param("t", t).query(Boolean.class).optional().orElse(false);
  }
  @Override public boolean setAutoSend(UUID t, UUID o, boolean on) {
    return db.sql("UPDATE outlets SET whatsapp_auto_send=:v WHERE id=:o AND tenant_id=:t").param("v", on).param("o", o).param("t", t).update() == 1;
  }
  @Override public Optional<UUID> outletOfBill(UUID t, UUID bill) {
    return db.sql("SELECT outlet_id FROM bills WHERE id=:b AND tenant_id=:t").param("b", bill).param("t", t).query(UUID.class).optional();
  }
  @Override public Optional<OutletTz> outletFacts(UUID t, UUID outlet) {
    return db.sql("SELECT timezone, name, currency_symbol FROM outlets WHERE id=:o AND tenant_id=:t").param("o", outlet).param("t", t)
        .query((r, i) -> new OutletTz(r.getString("timezone"), r.getString("name"), r.getString("currency_symbol"))).optional();
  }
}
