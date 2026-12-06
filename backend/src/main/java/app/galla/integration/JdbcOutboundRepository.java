package app.galla.integration;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcOutboundRepository implements OutboundRepository {
  private final JdbcClient db;
  JdbcOutboundRepository(JdbcClient db) { this.db = db; }
  private static Timestamp ts(Instant i) { return Timestamp.from(i); }

  @Override public Optional<String> provider(UUID accountId) { return db.sql("SELECT provider FROM integration_accounts WHERE id=:a").param("a", accountId).query(String.class).optional(); }
  @Override public boolean enqueue(UUID t, UUID a, String type, UUID extOrder, String payload, String dedupe) {
    return db.sql("INSERT INTO integration_sync_jobs (tenant_id, integration_account_id, job_type, external_order_id, payload, dedupe_key) VALUES (:t,:a,:ty,:o,CAST(:p AS jsonb),:d) ON CONFLICT (dedupe_key) DO NOTHING")
        .param("t", t).param("a", a).param("ty", type).param("o", extOrder).param("p", payload).param("d", dedupe).update() > 0;
  }
  @Override public List<Job> claimDue(int limit, Instant now, Duration stuckFor) {
    return db.sql("WITH c AS (SELECT id FROM integration_sync_jobs WHERE status IN ('PENDING','SENDING') AND next_attempt_at <= :now ORDER BY next_attempt_at LIMIT :n FOR UPDATE SKIP LOCKED) "
        + "UPDATE integration_sync_jobs j SET status='SENDING', attempts=j.attempts+1, next_attempt_at=:stuck FROM c WHERE j.id=c.id "
        + "RETURNING j.id, j.tenant_id, j.integration_account_id, j.job_type, j.external_order_id, j.payload::text AS payload, j.attempts")
        .param("now", ts(now)).param("n", limit).param("stuck", ts(now.plus(stuckFor)))
        .query((r, i) -> new Job(r.getObject("id", UUID.class), r.getObject("tenant_id", UUID.class), r.getObject("integration_account_id", UUID.class), r.getString("job_type"),
            r.getObject("external_order_id", UUID.class), r.getString("payload"), r.getInt("attempts"))).list();
  }
  @Override public Optional<Destination> destination(UUID accountId, UUID externalOrderId) {
    return db.sql("SELECT a.provider, a.status, a.external_store_id, a.credentials_encrypted, o.external_order_id FROM integration_accounts a LEFT JOIN external_orders o ON o.id=:o AND o.integration_account_id=a.id WHERE a.id=:a")
        .param("a", accountId).param("o", externalOrderId).query((r, i) -> new Destination(r.getString("provider"), r.getString("status"), r.getString("external_store_id"), r.getString("credentials_encrypted"), r.getString("external_order_id"))).optional();
  }
  @Override public void markSent(UUID id, Instant now) { db.sql("UPDATE integration_sync_jobs SET status='SENT', sent_at=:n, last_error=NULL WHERE id=:i").param("n", ts(now)).param("i", id).update(); }
  @Override public void markRetry(UUID id, Instant next, String error) { db.sql("UPDATE integration_sync_jobs SET status='PENDING', next_attempt_at=:n, last_error=:e WHERE id=:i").param("n", ts(next)).param("e", error).param("i", id).update(); }
  @Override public void markFailed(UUID id, String error) { db.sql("UPDATE integration_sync_jobs SET status='FAILED', last_error=:e WHERE id=:i").param("e", error).param("i", id).update(); }
  @Override public void accountOk(UUID a, Instant now) { db.sql("UPDATE integration_accounts SET last_sync_at=:n, last_error=NULL WHERE id=:a").param("n", ts(now)).param("a", a).update(); }
  @Override public void accountError(UUID a, String error) { db.sql("UPDATE integration_accounts SET last_error=:e WHERE id=:a").param("e", error).param("a", a).update(); }
}
