package app.galla.notify;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcOutboxRepository implements OutboxRepository {
  private static final ObjectMapper JSON = new ObjectMapper();
  private final JdbcClient db;
  JdbcOutboxRepository(JdbcClient db) { this.db = db; }
  private static String json(Object o) { try { return JSON.writeValueAsString(o); } catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException(e); } }

  @Override public boolean enqueueEmail(UUID t, String to, String template, Map<String, String> payload, String key) {
    return db.sql("INSERT INTO notification_outbox(tenant_id,channel,recipient,template_code,payload,dedupe_key) VALUES (:t,'EMAIL',:r,:c,CAST(:p AS jsonb),:k) ON CONFLICT (dedupe_key) DO NOTHING")
        .param("t", t).param("r", to).param("c", template).param("p", json(payload)).param("k", key).update() == 1;
  }
  @Override public List<Item> claimDueEmails(int limit) {
    return db.sql("""
      WITH c AS (SELECT id FROM notification_outbox WHERE channel='EMAIL' AND status IN ('PENDING','SENDING') AND next_attempt_at <= now() ORDER BY next_attempt_at LIMIT :n FOR UPDATE SKIP LOCKED)
      UPDATE notification_outbox o SET status='SENDING', attempts=o.attempts+1, next_attempt_at=now()+interval '5 minutes' FROM c WHERE o.id=c.id
      RETURNING o.id, o.tenant_id, o.recipient, o.template_code, o.payload::text AS payload, o.attempts""").param("n", limit).query((r, i) -> {
        Map<String, String> p;
        try { p = JSON.readValue(r.getString("payload"), new TypeReference<Map<String, String>>() {}); } catch (com.fasterxml.jackson.core.JsonProcessingException e) { p = Map.of(); }
        return new Item(r.getObject("id", UUID.class), r.getObject("tenant_id", UUID.class), r.getString("recipient"), r.getString("template_code"), p, r.getInt("attempts"));
      }).list();
  }
  @Override public void markSent(UUID id) { db.sql("UPDATE notification_outbox SET status='SENT', sent_at=now(), last_error=NULL WHERE id=:id").param("id", id).update(); }
  @Override public void markRetry(UUID id, String error, Instant next) { db.sql("UPDATE notification_outbox SET status='PENDING', last_error=:e, next_attempt_at=:n WHERE id=:id").param("e", trim(error)).param("n", Timestamp.from(next)).param("id", id).update(); }
  @Override public void markFailed(UUID id, String error) { db.sql("UPDATE notification_outbox SET status='FAILED', last_error=:e WHERE id=:id").param("e", trim(error)).param("id", id).update(); }
  @Override public String tenantName(UUID t) { return db.sql("SELECT name FROM tenants WHERE id=:t").param("t", t).query(String.class).optional().orElse("there"); }
  @Override public List<LogRow> recent(int limit) {
    return db.sql("SELECT o.id, o.tenant_id, t.name AS restaurant, o.recipient, o.template_code, o.status, o.attempts, o.last_error, o.created_at, o.sent_at FROM notification_outbox o LEFT JOIN tenants t ON t.id=o.tenant_id WHERE o.channel='EMAIL' ORDER BY o.created_at DESC, o.id LIMIT :n")
        .param("n", limit).query((r, i) -> new LogRow(r.getObject("id", UUID.class), r.getObject("tenant_id", UUID.class), r.getString("restaurant"), r.getString("recipient"), r.getString("template_code"), r.getString("status"), r.getInt("attempts"), r.getString("last_error"),
            r.getTimestamp("created_at").toInstant(), r.getTimestamp("sent_at") == null ? null : r.getTimestamp("sent_at").toInstant())).list();
  }
  @Override public Map<String, Integer> statusCounts() {
    var m = new java.util.TreeMap<String, Integer>();
    db.sql("SELECT status, count(*) AS n FROM notification_outbox WHERE channel='EMAIL' AND created_at > now() - interval '30 days' GROUP BY status").query((r, i) -> { m.put(r.getString("status"), r.getInt("n")); return 0; }).list();
    return m;
  }
  @Override public boolean retryFailed(UUID id) { return db.sql("UPDATE notification_outbox SET status='PENDING', attempts=0, next_attempt_at=now() WHERE id=:id AND channel='EMAIL' AND status='FAILED'").param("id", id).update() == 1; }
  private static String trim(String s) { return s == null ? null : s.length() > 500 ? s.substring(0, 500) : s; }
}
