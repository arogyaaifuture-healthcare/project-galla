package app.galla.printing;
import app.galla.printing.AgentDtos.*;
import app.galla.printing.PrintAgentRepository.AgentRef;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcPrintAgentRepository implements PrintAgentRepository {
  private final JdbcClient db;
  JdbcPrintAgentRepository(JdbcClient db) { this.db = db; }
  private static RowMapper<AgentView> view(Instant onlineSince) {
    return (r, i) -> { var seen = r.getTimestamp("last_seen_at"); var at = seen == null ? null : seen.toInstant();
      return new AgentView(r.getObject("id", UUID.class), r.getObject("outlet_id", UUID.class), r.getString("name"), r.getBoolean("active"), at, at != null && !at.isBefore(onlineSince)); };
  }
  @Override public AgentView insert(UUID t, UUID o, String name, String hash) {
    return db.sql("INSERT INTO print_agents(tenant_id,outlet_id,name,token_hash) VALUES (:t,:o,:n,:h) RETURNING id, outlet_id, name, active, last_seen_at")
        .param("t", t).param("o", o).param("n", name.trim()).param("h", hash).query(view(Instant.MAX)).single();
  }
  @Override public List<AgentView> list(UUID t, UUID o, Instant since) {
    return db.sql("SELECT id, outlet_id, name, active, last_seen_at FROM print_agents WHERE tenant_id=:t AND outlet_id=:o ORDER BY name").param("t", t).param("o", o).query(view(since)).list();
  }
  @Override public Optional<AgentView> setActive(UUID t, UUID id, boolean active, Instant since) {
    return db.sql("UPDATE print_agents SET active=:a WHERE tenant_id=:t AND id=:id RETURNING id, outlet_id, name, active, last_seen_at").param("a", active).param("t", t).param("id", id).query(view(since)).optional();
  }
  @Override public Optional<AgentRef> byTokenHash(String h) {
    return db.sql("SELECT id, tenant_id, outlet_id FROM print_agents WHERE token_hash=:h AND active").param("h", h)
        .query((r, i) -> new AgentRef(r.getObject("id", UUID.class), r.getObject("tenant_id", UUID.class), r.getObject("outlet_id", UUID.class))).optional();
  }
  @Override public void touch(UUID agent, Instant now) { db.sql("UPDATE print_agents SET last_seen_at=:n WHERE id=:a").param("n", Timestamp.from(now)).param("a", agent).update(); }

  @Override public List<AgentJob> claim(UUID agent, int limit, int maxAttempts, Instant staleBefore, Instant now) {
    return db.sql("""
        WITH c AS (
          UPDATE print_jobs SET status='CLAIMED', claimed_at=:now, attempts=attempts+1
          WHERE id IN (SELECT j.id FROM print_jobs j JOIN printers p ON p.id=j.printer_id
                       WHERE p.agent_id=:a AND j.attempts < :max AND (j.status='PENDING' OR (j.status='CLAIMED' AND j.claimed_at < :stale))
                       ORDER BY j.created_at LIMIT :lim FOR UPDATE OF j SKIP LOCKED)
          RETURNING id, printer_id, payload, attempts)
        SELECT c.id, c.printer_id, p.device_address, c.payload, c.attempts FROM c JOIN printers p ON p.id=c.printer_id ORDER BY c.attempts, c.id""")
        .param("now", Timestamp.from(now)).param("a", agent).param("max", maxAttempts).param("stale", Timestamp.from(staleBefore)).param("lim", limit)
        .query((r, i) -> new AgentJob(r.getObject("id", UUID.class), r.getObject("printer_id", UUID.class), r.getString("device_address"), Base64.getEncoder().encodeToString(r.getBytes("payload")), r.getInt("attempts"))).list();
  }
  @Override public boolean complete(UUID agent, UUID job, boolean ok, String error, int maxAttempts, Instant now) {
    return db.sql("""
        UPDATE print_jobs j SET status = CASE WHEN :ok THEN 'PRINTED' WHEN j.attempts >= :max THEN 'FAILED' ELSE 'PENDING' END,
               printed_at = CASE WHEN :ok THEN CAST(:now AS timestamptz) ELSE j.printed_at END, last_error = CASE WHEN :ok THEN NULL ELSE left(coalesce(:err,'Printing failed'), 300) END
        FROM printers p WHERE j.id=:job AND j.status='CLAIMED' AND p.id=j.printer_id AND p.agent_id=:a""")
        .param("ok", ok).param("max", maxAttempts).param("now", Timestamp.from(now)).param("err", error).param("job", job).param("a", agent).update() == 1;
  }
  @Override public List<JobView> jobs(UUID t, UUID o, int limit) {
    return db.sql("SELECT j.id, j.printer_id, p.name AS printer, j.doc_type, j.status, j.attempts, j.last_error, j.created_at, j.printed_at FROM print_jobs j JOIN printers p ON p.id=j.printer_id WHERE j.tenant_id=:t AND j.outlet_id=:o ORDER BY j.created_at DESC LIMIT :l")
        .param("t", t).param("o", o).param("l", limit)
        .query((r, i) -> new JobView(r.getObject("id", UUID.class), r.getObject("printer_id", UUID.class), r.getString("printer"), r.getString("doc_type"), r.getString("status"), r.getInt("attempts"), r.getString("last_error"),
            r.getTimestamp("created_at").toInstant(), r.getTimestamp("printed_at") == null ? null : r.getTimestamp("printed_at").toInstant())).list();
  }
  @Override public boolean retry(UUID t, UUID job) {
    return db.sql("UPDATE print_jobs SET status='PENDING', attempts=0, last_error=NULL WHERE tenant_id=:t AND id=:j AND status='FAILED'").param("t", t).param("j", job).update() == 1;
  }
}
