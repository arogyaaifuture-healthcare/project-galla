package app.galla.platform;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcPlatformOtpRepository implements PlatformOtpRepository {
  private final JdbcClient db;
  JdbcPlatformOtpRepository(JdbcClient db) { this.db = db; }
  @Override public Optional<Instant> lastCreatedAt(UUID userId) {
    return db.sql("SELECT max(created_at) FROM platform_login_codes WHERE platform_user_id=:u").param("u", userId).query((r, i) -> r.getTimestamp(1)).optional().map(t -> t == null ? null : t.toInstant());
  }
  @Override public void replace(UUID userId, String hash, Instant expiresAt) {
    db.sql("UPDATE platform_login_codes SET consumed_at=now() WHERE platform_user_id=:u AND consumed_at IS NULL").param("u", userId).update();
    db.sql("INSERT INTO platform_login_codes(platform_user_id,code_hash,expires_at) VALUES (:u,:h,:e)").param("u", userId).param("h", hash).param("e", Timestamp.from(expiresAt)).update();
  }
  @Override public Optional<Code> active(UUID userId, Instant now) {
    return db.sql("SELECT id, code_hash, attempts FROM platform_login_codes WHERE platform_user_id=:u AND consumed_at IS NULL AND expires_at > :n ORDER BY created_at DESC LIMIT 1")
        .param("u", userId).param("n", Timestamp.from(now)).query((r, i) -> new Code(r.getObject("id", UUID.class), r.getString("code_hash"), r.getInt("attempts"))).optional();
  }
  @Override public int addFailure(UUID id) {
    return db.sql("UPDATE platform_login_codes SET attempts=attempts+1 WHERE id=:i RETURNING attempts").param("i", id).query(Integer.class).single();
  }
  @Override public boolean consume(UUID id) { return db.sql("UPDATE platform_login_codes SET consumed_at=now() WHERE id=:i AND consumed_at IS NULL").param("i", id).update() == 1; }
  @Override public void deleteOlderThan(UUID userId, Instant cutoff) { db.sql("DELETE FROM platform_login_codes WHERE platform_user_id=:u AND created_at < :c").param("u", userId).param("c", Timestamp.from(cutoff)).update(); }
}
