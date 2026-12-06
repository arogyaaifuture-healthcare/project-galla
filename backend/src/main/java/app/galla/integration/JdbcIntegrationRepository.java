package app.galla.integration;
import app.galla.integration.IntegrationDtos.AccountView;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcIntegrationRepository implements IntegrationRepository {
  private static final String COLS = "id, outlet_id, provider, kind, display_name, external_store_id, status, auto_accept, accept_sla_seconds, store_open, last_error, last_sync_at, version";
  private final JdbcClient db;
  JdbcIntegrationRepository(JdbcClient db) { this.db = db; }

  private static AccountView view(ResultSet r, int i) throws SQLException {
    var sync = r.getTimestamp("last_sync_at");
    return new AccountView(r.getObject("id", UUID.class), r.getObject("outlet_id", UUID.class), r.getString("provider"), r.getString("kind"), r.getString("display_name"), r.getString("external_store_id"),
        r.getString("status"), r.getBoolean("auto_accept"), r.getInt("accept_sla_seconds"), r.getBoolean("store_open"), r.getString("last_error"), sync == null ? null : sync.toInstant(), r.getLong("version"));
  }
  @Override public boolean outletBelongsToTenant(UUID t, UUID o) {
    return !db.sql("SELECT 1 FROM outlets WHERE id=:o AND tenant_id=:t").param("o", o).param("t", t).query().listOfRows().isEmpty();
  }
  @Override public UUID insert(UUID t, UUID outlet, String provider, String kind, String displayName, String storeId, String cred, String hook) {
    return db.sql("INSERT INTO integration_accounts (tenant_id, outlet_id, provider, kind, display_name, external_store_id, credentials_encrypted, webhook_secret_encrypted) VALUES (:t,:o,:p,:k,:d,:s,:c,:h) RETURNING id")
        .param("t", t).param("o", outlet).param("p", provider).param("k", kind).param("d", displayName).param("s", storeId).param("c", cred).param("h", hook).query(UUID.class).single();
  }
  @Override public List<AccountView> list(UUID t, UUID outletId) {
    return db.sql("SELECT " + COLS + " FROM integration_accounts WHERE tenant_id=:t AND (CAST(:o AS uuid) IS NULL OR outlet_id=:o) ORDER BY (status='DISABLED'), display_name, created_at")
        .param("t", t).param("o", outletId).query(JdbcIntegrationRepository::view).list();
  }
  @Override public Optional<AccountView> find(UUID t, UUID id) {
    return db.sql("SELECT " + COLS + " FROM integration_accounts WHERE tenant_id=:t AND id=:i").param("t", t).param("i", id).query(JdbcIntegrationRepository::view).optional();
  }
  @Override public void update(UUID t, UUID id, String displayName, String cred, String hook, Boolean autoAccept, Integer sla, Boolean storeOpen, String status, boolean resetError) {
    db.sql("UPDATE integration_accounts SET display_name=COALESCE(:d,display_name), credentials_encrypted=COALESCE(:c,credentials_encrypted), webhook_secret_encrypted=COALESCE(:h,webhook_secret_encrypted), "
        + "auto_accept=COALESCE(:a,auto_accept), accept_sla_seconds=COALESCE(:s,accept_sla_seconds), store_open=COALESCE(:so,store_open), status=COALESCE(:st,status), "
        + "last_error=CASE WHEN :re THEN NULL ELSE last_error END, updated_at=now(), version=version+1 WHERE tenant_id=:t AND id=:i")
        .param("d", displayName).param("c", cred).param("h", hook).param("a", autoAccept).param("s", sla).param("so", storeOpen).param("st", status).param("re", resetError).param("t", t).param("i", id).update();
  }
}
