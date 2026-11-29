package app.galla.idempotency;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcIdempotencyStore implements IdempotencyStore {
  private final JdbcClient db;
  JdbcIdempotencyStore(JdbcClient db) { this.db = db; }

  @Override public boolean claim(String key, UUID user, String endpoint, String requestHash) {
    // expire a stale record for this key first so a reused key after 24 h works
    db.sql("DELETE FROM idempotency_keys WHERE key=:k AND user_id=:u AND endpoint=:e AND created_at < now() - interval '24 hours'")
        .param("k", key).param("u", user).param("e", endpoint).update();
    return db.sql("INSERT INTO idempotency_keys(key,user_id,endpoint,request_hash,response_status) VALUES (:k,:u,:e,:h,0) ON CONFLICT DO NOTHING")
        .param("k", key).param("u", user).param("e", endpoint).param("h", requestHash).update() == 1;
  }
  @Override public Optional<Stored> find(String key, UUID user, String endpoint) {
    return db.sql("SELECT request_hash, response_status, response_body::text AS body FROM idempotency_keys WHERE key=:k AND user_id=:u AND endpoint=:e")
        .param("k", key).param("u", user).param("e", endpoint)
        .query((r, i) -> new Stored(r.getString("request_hash"), r.getInt("response_status"), r.getString("body"))).optional();
  }
  @Override public void complete(String key, UUID user, String endpoint, int status, String body) {
    db.sql("UPDATE idempotency_keys SET response_status=:s, response_body=CAST(:b AS jsonb) WHERE key=:k AND user_id=:u AND endpoint=:e")
        .param("s", status).param("b", body == null || body.isBlank() ? null : body).param("k", key).param("u", user).param("e", endpoint).update();
  }
  @Override public void release(String key, UUID user, String endpoint) {
    db.sql("DELETE FROM idempotency_keys WHERE key=:k AND user_id=:u AND endpoint=:e").param("k", key).param("u", user).param("e", endpoint).update();
  }
  @Override public int purgeOlderThanHours(int hours) {
    return db.sql("DELETE FROM idempotency_keys WHERE created_at < now() - make_interval(hours => :h)").param("h", hours).update();
  }
}
