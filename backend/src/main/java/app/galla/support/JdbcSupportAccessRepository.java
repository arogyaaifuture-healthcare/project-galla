package app.galla.support;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
@Repository
class JdbcSupportAccessRepository implements SupportAccessRepository {
  private final JdbcClient db;
  JdbcSupportAccessRepository(JdbcClient db) { this.db = db; }
  @Override public UUID create(UUID t, UUID by, Instant exp) {
    return db.sql("INSERT INTO support_access_grants(tenant_id,granted_by,expires_at) VALUES (:t,:u,:e) RETURNING id").param("t", t).param("u", by).param("e", Timestamp.from(exp)).query(UUID.class).single();
  }
  @Override public List<Grant> active(UUID t, Instant now) {
    return db.sql("SELECT g.id, g.expires_at, g.created_at, u.full_name FROM support_access_grants g JOIN users u ON u.id=g.granted_by WHERE g.tenant_id=:t AND g.revoked_at IS NULL AND g.expires_at > :n ORDER BY g.expires_at DESC")
        .param("t", t).param("n", Timestamp.from(now)).query((r, i) -> new Grant(r.getObject(1, UUID.class), r.getTimestamp(2).toInstant(), r.getTimestamp(3).toInstant(), r.getString(4))).list();
  }
  @Override public boolean revoke(UUID t, UUID id, Instant now) {
    return db.sql("UPDATE support_access_grants SET revoked_at=:n WHERE id=:id AND tenant_id=:t AND revoked_at IS NULL AND expires_at > :n").param("n", Timestamp.from(now)).param("id", id).param("t", t).update() == 1;
  }
  @Override public boolean hasActive(UUID t, Instant now) {
    return db.sql("SELECT count(*) FROM support_access_grants WHERE tenant_id=:t AND revoked_at IS NULL AND expires_at > :n").param("t", t).param("n", Timestamp.from(now)).query(Integer.class).single() > 0;
  }
  @Override public List<TenantGrant> tenantsAllowing(Instant now) {
    return db.sql("SELECT g.tenant_id, t.name, max(g.expires_at) FROM support_access_grants g JOIN tenants t ON t.id=g.tenant_id WHERE g.revoked_at IS NULL AND g.expires_at > :n GROUP BY g.tenant_id, t.name ORDER BY t.name")
        .param("n", Timestamp.from(now)).query((r, i) -> new TenantGrant(r.getObject(1, UUID.class), r.getString(2), r.getTimestamp(3).toInstant())).list();
  }
}
