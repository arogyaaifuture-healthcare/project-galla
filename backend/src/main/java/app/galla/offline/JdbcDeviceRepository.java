package app.galla.offline;
import app.galla.offline.DeviceDtos.DeviceView;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcDeviceRepository implements DeviceRepository {
  private static final String COLS = "id, outlet_id, name, series_code, status, registered_at, registration_count, last_seen_at, pending_count, last_reported_seq, last_reported_fiscal_year, clock_skew_seconds, app_version, pairing_expires_at";
  private final JdbcClient db;
  JdbcDeviceRepository(JdbcClient db) { this.db = db; }
  private static Instant at(java.sql.ResultSet r, String c) throws java.sql.SQLException { var t = r.getTimestamp(c); return t == null ? null : t.toInstant(); }
  private static RowMapper<DeviceView> view(Instant onlineSince) {
    return (r, i) -> { var seen = at(r, "last_seen_at"); var seq = r.getObject("last_reported_seq", Integer.class); var skew = r.getObject("clock_skew_seconds", Integer.class);
      return new DeviceView(r.getObject("id", UUID.class), r.getObject("outlet_id", UUID.class), r.getString("name"), r.getString("series_code"), r.getString("status"), at(r, "registered_at"), r.getInt("registration_count"),
          seen, seen != null && !seen.isBefore(onlineSince), r.getInt("pending_count"), seq, r.getString("last_reported_fiscal_year"), skew, r.getString("app_version"), at(r, "pairing_expires_at")); };
  }
  private static final RowMapper<Ref> REF = (r, i) -> new Ref(r.getObject("id", UUID.class), r.getObject("tenant_id", UUID.class), r.getObject("outlet_id", UUID.class), r.getString("status"), r.getString("name"), r.getString("series_code"), r.getInt("registration_count"));

  @Override public Optional<Boolean> offlineEnabled(UUID t, UUID o) { return db.sql("SELECT offline_enabled FROM outlets WHERE id=:o AND tenant_id=:t").param("o", o).param("t", t).query(Boolean.class).optional(); }
  @Override public UUID insert(UUID t, UUID o, String name, String series, String hash, Instant expires, UUID by) {
    return db.sql("INSERT INTO devices(tenant_id,outlet_id,name,series_code,pairing_code_hash,pairing_expires_at,created_by) VALUES (:t,:o,:n,:s,:h,:e,:b) RETURNING id")
        .param("t", t).param("o", o).param("n", name.trim()).param("s", series).param("h", hash).param("e", Timestamp.from(expires)).param("b", by).query(UUID.class).single();
  }
  @Override public List<DeviceView> list(UUID t, UUID o, Instant since) { return db.sql("SELECT " + COLS + " FROM devices WHERE tenant_id=:t AND outlet_id=:o ORDER BY series_code").param("t", t).param("o", o).query(view(since)).list(); }
  @Override public Optional<DeviceView> get(UUID t, UUID id, Instant since) { return db.sql("SELECT " + COLS + " FROM devices WHERE tenant_id=:t AND id=:i").param("t", t).param("i", id).query(view(since)).optional(); }
  @Override public boolean setPairingCode(UUID t, UUID id, String hash, Instant expires) {
    return db.sql("UPDATE devices SET pairing_code_hash=:h, pairing_expires_at=:e, updated_at=now(), version=version+1 WHERE tenant_id=:t AND id=:i AND status<>'REVOKED'").param("h", hash).param("e", Timestamp.from(expires)).param("t", t).param("i", id).update() == 1;
  }
  @Override public Optional<Ref> pair(String hash, Instant now, String keyHash, String userAgent) {
    return db.sql("""
        UPDATE devices SET status='ACTIVE', device_key_hash=:k, registered_at=CAST(:n AS timestamptz), registration_count=registration_count+1, pairing_code_hash=NULL, pairing_expires_at=NULL,
               user_agent=left(:ua, 300), updated_at=now(), version=version+1
        WHERE pairing_code_hash=:h AND pairing_expires_at > :n AND status<>'REVOKED'
        RETURNING id, tenant_id, outlet_id, status, name, series_code, registration_count""")
        .param("k", keyHash).param("n", Timestamp.from(now)).param("ua", userAgent).param("h", hash).query(REF).optional();
  }
  @Override public boolean revoke(UUID t, UUID id, UUID by, Instant now) {
    return db.sql("UPDATE devices SET status='REVOKED', revoked_at=:n, revoked_by=:b, pairing_code_hash=NULL, pairing_expires_at=NULL, updated_at=now(), version=version+1 WHERE tenant_id=:t AND id=:i AND status<>'REVOKED'")
        .param("n", Timestamp.from(now)).param("b", by).param("t", t).param("i", id).update() == 1;
  }
  @Override public Optional<Ref> byKeyHash(String h) { return db.sql("SELECT id, tenant_id, outlet_id, status, name, series_code, registration_count FROM devices WHERE device_key_hash=:h").param("h", h).query(REF).optional(); }
  @Override public Optional<Ref> byId(UUID t, UUID id) { return db.sql("SELECT id, tenant_id, outlet_id, status, name, series_code, registration_count FROM devices WHERE tenant_id=:t AND id=:i").param("t", t).param("i", id).query(REF).optional(); }
  @Override public void heartbeat(UUID id, Instant now, int pending, Integer seq, String fy, String app, int skew) {
    boolean both = seq != null && fy != null && !fy.isBlank();
    db.sql("""
        UPDATE devices SET last_seen_at=:n, pending_count=:p, app_version=left(:a, 40), clock_skew_seconds=:s,
               last_reported_seq = CASE WHEN :both THEN CAST(:q AS int) ELSE last_reported_seq END,
               last_reported_fiscal_year = CASE WHEN :both THEN :fy ELSE last_reported_fiscal_year END
        WHERE id=:i""")
        .param("n", Timestamp.from(now)).param("p", pending).param("a", app).param("s", skew).param("both", both).param("q", seq).param("fy", fy).param("i", id).update();
  }

  @Override public Optional<Instant> revokedAt(UUID t, UUID id) { return db.sql("SELECT revoked_at FROM devices WHERE id=:i AND tenant_id=:t").param("i", id).param("t", t).query((r, i) -> at(r, "revoked_at")).optional(); }
  @Override public Optional<app.galla.offline.DeviceDtos.OfflineSettings> offlineSettings(UUID t, UUID o) {
    return db.sql("SELECT offline_enabled, offline_max_hours FROM outlets WHERE id=:o AND tenant_id=:t").param("o", o).param("t", t).query((r, i) -> new app.galla.offline.DeviceDtos.OfflineSettings(r.getBoolean(1), r.getInt(2))).optional();
  }
  @Override public boolean updateOfflineSettings(UUID t, UUID o, boolean enabled, int hours) {
    return db.sql("UPDATE outlets SET offline_enabled=:e, offline_max_hours=:h WHERE id=:o AND tenant_id=:t").param("e", enabled).param("h", hours).param("o", o).param("t", t).update() == 1;
  }
}
