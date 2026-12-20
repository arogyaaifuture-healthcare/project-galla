package app.galla.insights;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcInsightsRepository implements InsightsRepository {
  private final JdbcClient db;
  JdbcInsightsRepository(JdbcClient db) { this.db = db; }
  @Override public int askedSince(UUID tenant, Instant since) {
    return db.sql("SELECT count(*) FROM ai_usage WHERE tenant_id=:t AND asked_at >= :s").param("t", tenant).param("s", Timestamp.from(since)).query(Integer.class).single();
  }
  @Override public void recordUsage(UUID tenant, UUID user, Instant at, String tool, boolean ok, int inputTokens, int outputTokens) {
    db.sql("INSERT INTO ai_usage(tenant_id,user_id,asked_at,tool,ok,input_tokens,output_tokens) VALUES (:t,:u,:at,:tool,:ok,:i,:o)")
        .param("t", tenant).param("u", user).param("at", Timestamp.from(at)).param("tool", tool).param("ok", ok).param("i", inputTokens).param("o", outputTokens).update();
  }
}
