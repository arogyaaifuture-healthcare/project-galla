package app.galla.platform;
import java.sql.Timestamp;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
@Repository
class JdbcPlatformUserRepository implements PlatformUserRepository {
  private final JdbcClient db;
  JdbcPlatformUserRepository(JdbcClient db) { this.db = db; }
  private static final org.springframework.jdbc.core.RowMapper<PUser> PUSER = (r, i) -> {
    Timestamp l = r.getTimestamp("locked_until");
    return new PUser(r.getObject("id", UUID.class), r.getString("email"), r.getString("full_name"), r.getString("password_hash"), r.getString("role"), r.getString("status"), l == null ? null : l.toInstant(), r.getBoolean("totp_enabled"));
  };
  private static final String COLS = "id,email,full_name,password_hash,role,status,locked_until,totp_enabled";
  @Override public Optional<PUser> findByEmail(String email) { return db.sql("SELECT " + COLS + " FROM platform_users WHERE lower(email)=lower(:e)").param("e", email).query(PUSER).optional(); }
  @Override public Optional<PUser> findById(UUID id) { return db.sql("SELECT " + COLS + " FROM platform_users WHERE id=:id").param("id", id).query(PUSER).optional(); }
  @Override public TwoFactor twoFactor(UUID id) {
    return db.sql("SELECT totp_secret_encrypted, totp_enabled, coalesce(totp_last_step,0) AS step FROM platform_users WHERE id=:id").param("id", id).query((r, i) -> new TwoFactor(r.getString(1), r.getBoolean(2), r.getLong(3))).single();
  }
  @Override public void saveSecret(UUID id, String enc) {
    db.sql("DELETE FROM platform_recovery_codes WHERE platform_user_id=:id").param("id", id).update();
    db.sql("UPDATE platform_users SET totp_secret_encrypted=:s, totp_enabled=false, totp_last_step=NULL, version=version+1, updated_at=now() WHERE id=:id").param("s", enc).param("id", id).update();
  }
  @Override public void enableTwoFactor(UUID id, long step, java.util.List<String> hashes) {
    db.sql("UPDATE platform_users SET totp_enabled=true, totp_last_step=:st, version=version+1, updated_at=now() WHERE id=:id").param("st", step).param("id", id).update();
    for (String h : hashes) db.sql("INSERT INTO platform_recovery_codes(platform_user_id, code_hash) VALUES (:id,:h)").param("id", id).param("h", h).update();
  }
  @Override public void disableTwoFactor(UUID id) {
    db.sql("DELETE FROM platform_recovery_codes WHERE platform_user_id=:id").param("id", id).update();
    db.sql("UPDATE platform_users SET totp_enabled=false, totp_secret_encrypted=NULL, totp_last_step=NULL, version=version+1, updated_at=now() WHERE id=:id").param("id", id).update();
  }
  @Override public boolean advanceStep(UUID id, long step) {
    return db.sql("UPDATE platform_users SET totp_last_step=:s WHERE id=:id AND (totp_last_step IS NULL OR totp_last_step < :s)").param("s", step).param("id", id).update() == 1;
  }
  @Override public boolean useRecoveryCode(UUID id, String hash) {
    return db.sql("UPDATE platform_recovery_codes SET used_at=now() WHERE platform_user_id=:id AND code_hash=:h AND used_at IS NULL").param("id", id).param("h", hash).update() == 1;
  }
  @Override public java.util.List<PUser> list() { return db.sql("SELECT " + COLS + " FROM platform_users ORDER BY created_at").query(PUSER).list(); }
  @Override public boolean setStatus(UUID id, String status) { return db.sql("UPDATE platform_users SET status=:s, version=version+1, updated_at=now() WHERE id=:id").param("s", status).param("id", id).update() == 1; }
  @Override public int countActiveSuperAdmins() { return db.sql("SELECT count(*) FROM platform_users WHERE role='SUPER_ADMIN' AND status='ACTIVE'").query(Integer.class).single(); }
  @Override public boolean anyExist() { return db.sql("SELECT count(*) FROM platform_users").query(Integer.class).single() > 0; }
  @Override public UUID create(String email, String name, String hash, String role) {
    return db.sql("INSERT INTO platform_users(email,full_name,password_hash,role) VALUES (:e,:n,:p,:r) RETURNING id").param("e", email).param("n", name).param("p", hash).param("r", role).query(UUID.class).single();
  }
  @Override public void recordFailedLogin(UUID id, int max, int lockMinutes) {
    db.sql("UPDATE platform_users SET failed_login_attempts=failed_login_attempts+1, locked_until=CASE WHEN failed_login_attempts+1>=:m THEN now()+make_interval(mins=>:l) ELSE locked_until END, updated_at=now() WHERE id=:id")
      .param("m", max).param("l", lockMinutes).param("id", id).update();
  }
  @Override public void recordSuccessfulLogin(UUID id) { db.sql("UPDATE platform_users SET failed_login_attempts=0, locked_until=NULL, last_login_at=now() WHERE id=:id").param("id", id).update(); }
}
