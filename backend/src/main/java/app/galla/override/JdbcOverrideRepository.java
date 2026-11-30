package app.galla.override;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcOverrideRepository implements OverrideRepository {
  private final JdbcClient db;
  JdbcOverrideRepository(JdbcClient db) { this.db = db; }
  @Override public boolean outletBelongsToTenant(UUID t, UUID o) { return !db.sql("SELECT 1 FROM outlets WHERE id=:o AND tenant_id=:t").param("o", o).param("t", t).query().listOfRows().isEmpty(); }
  @Override public void setPin(UUID t, UUID u, String hash) {
    db.sql("UPDATE users SET pin_hash=:h, pin_failed_attempts=0, pin_locked_until=NULL, updated_at=now() WHERE id=:u AND tenant_id=:t").param("h", hash).param("u", u).param("t", t).update();
  }
  @Override public Optional<PinState> pinState(UUID t, UUID u) {
    return db.sql("SELECT pin_failed_attempts, pin_locked_until FROM users WHERE id=:u AND tenant_id=:t").param("u", u).param("t", t)
        .query((r, i) -> { Timestamp ts = r.getTimestamp("pin_locked_until"); return new PinState(r.getInt("pin_failed_attempts"), ts == null ? null : ts.toInstant()); }).optional();
  }
  @Override public List<Approver> approvers(UUID t) {
    return db.sql("SELECT id, pin_hash FROM users WHERE tenant_id=:t AND status='ACTIVE' AND role IN ('OWNER','MANAGER') AND pin_hash IS NOT NULL").param("t", t)
        .query((r, i) -> new Approver(r.getObject("id", UUID.class), r.getString("pin_hash"))).list();
  }
  @Override public void recordFailure(UUID u, int max, int lockSeconds) {
    db.sql("""
        UPDATE users SET pin_failed_attempts = CASE WHEN pin_failed_attempts + 1 >= :max THEN 0 ELSE pin_failed_attempts + 1 END,
          pin_locked_until = CASE WHEN pin_failed_attempts + 1 >= :max THEN now() + make_interval(secs => :lock) ELSE pin_locked_until END
        WHERE id=:u""").param("max", max).param("lock", lockSeconds).param("u", u).update();
  }
  @Override public void clearFailures(UUID u) { db.sql("UPDATE users SET pin_failed_attempts=0, pin_locked_until=NULL WHERE id=:u").param("u", u).update(); }
  @Override public void saveToken(UUID t, UUID o, UUID by, UUID approver, String hash, Instant exp) {
    db.sql("INSERT INTO override_tokens(tenant_id,outlet_id,requested_by,approver_id,token_hash,expires_at) VALUES (:t,:o,:by,:a,:h,:e)")
        .param("t", t).param("o", o).param("by", by).param("a", approver).param("h", hash).param("e", Timestamp.from(exp)).update();
  }
  @Override public Optional<UUID> consumeToken(UUID t, UUID o, UUID by, String hash) {
    return db.sql("""
        UPDATE override_tokens SET used_at=now()
        WHERE token_hash=:h AND tenant_id=:t AND outlet_id=:o AND requested_by=:by AND used_at IS NULL AND expires_at > now()
        RETURNING approver_id""").param("h", hash).param("t", t).param("o", o).param("by", by).query(UUID.class).optional();
  }
}
