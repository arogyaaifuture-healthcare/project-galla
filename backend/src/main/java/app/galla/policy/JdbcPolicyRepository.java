package app.galla.policy;
import app.galla.policy.PolicyDtos.*;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcPolicyRepository implements PolicyRepository {
  private final JdbcClient db;
  JdbcPolicyRepository(JdbcClient db) { this.db = db; }

  private static ReasonCodeView view(java.sql.ResultSet r, int i) throws java.sql.SQLException {
    return new ReasonCodeView(r.getObject("id", UUID.class), r.getString("kind"), r.getString("code"), r.getString("label"), r.getBoolean("active"));
  }
  @Override public boolean outletBelongsToTenant(UUID t, UUID o) {
    return !db.sql("SELECT 1 FROM outlets WHERE id=:o AND tenant_id=:t").param("o", o).param("t", t).query().listOfRows().isEmpty();
  }
  @Override public int countReasonCodes(UUID t, String kind) {
    return db.sql("SELECT count(*) FROM reason_codes WHERE tenant_id=:t AND kind=:k").param("t", t).param("k", kind).query(Integer.class).single();
  }
  @Override public void insertReasonCode(UUID t, String kind, String code, String label) {
    db.sql("INSERT INTO reason_codes (tenant_id, kind, code, label) VALUES (:t,:k,:c,:l)").param("t", t).param("k", kind).param("c", code).param("l", label).update();
  }
  @Override public List<ReasonCodeView> reasonCodes(UUID t, String kind) {
    return db.sql("SELECT id, kind, code, label, active FROM reason_codes WHERE tenant_id=:t AND kind=:k ORDER BY active DESC, label").param("t", t).param("k", kind).query(JdbcPolicyRepository::view).list();
  }
  @Override public Optional<ReasonCodeView> reasonCode(UUID t, UUID id) {
    return db.sql("SELECT id, kind, code, label, active FROM reason_codes WHERE tenant_id=:t AND id=:i").param("t", t).param("i", id).query(JdbcPolicyRepository::view).optional();
  }
  @Override public void updateReasonCode(UUID t, UUID id, String label, Boolean active) {
    db.sql("UPDATE reason_codes SET label=COALESCE(:l,label), active=COALESCE(:a,active) WHERE tenant_id=:t AND id=:i").param("l", label).param("a", active).param("t", t).param("i", id).update();
  }
  @Override public List<PermissionView> storedPermissions(UUID t, UUID o) {
    return db.sql("SELECT role, permission, allowed FROM outlet_role_permissions WHERE tenant_id=:t AND outlet_id=:o")
        .param("t", t).param("o", o).query((r, i) -> new PermissionView(r.getString("role"), r.getString("permission"), r.getBoolean("allowed"), true)).list();
  }
  @Override public void savePermission(UUID t, UUID o, String role, String permission, boolean allowed) {
    db.sql("INSERT INTO outlet_role_permissions (outlet_id, tenant_id, role, permission, allowed) VALUES (:o,:t,:r,:p,:a) ON CONFLICT (outlet_id, role, permission) DO UPDATE SET allowed = EXCLUDED.allowed")
        .param("o", o).param("t", t).param("r", role).param("p", permission).param("a", allowed).update();
  }
}
