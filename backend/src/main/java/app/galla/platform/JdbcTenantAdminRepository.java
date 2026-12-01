package app.galla.platform;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcTenantAdminRepository implements TenantAdminRepository {
  private final JdbcClient db;
  JdbcTenantAdminRepository(JdbcClient db) { this.db = db; }

  @Override public UUID createTenant(String name, String contactName, String contactEmail, String contactPhone, UUID createdBy) {
    UUID id = UUID.randomUUID();
    db.sql("INSERT INTO tenants(id,name,contact_name,contact_email,contact_phone,created_by) VALUES (:id,:n,:cn,:ce,:cp,:cb)")
        .param("id", id).param("n", name).param("cn", contactName).param("ce", contactEmail).param("cp", contactPhone).param("cb", createdBy).update();
    return id;
  }
  @Override public UUID createOutlet(UUID tenantId, String name, String timezone) {
    UUID id = UUID.randomUUID();
    db.sql("""
      INSERT INTO outlets(id,tenant_id,code,name,country_code,timezone,currency_code,currency_symbol,prices_include_tax,fiscal_year_start_month)
      VALUES (:id,:t,'MAIN',:n,'IN',:tz,'INR','₹',false,4)""").param("id", id).param("t", tenantId).param("n", name).param("tz", timezone).update();
    return id;
  }
  @Override public UUID createOwner(UUID tenantId, String name, String email, String phone, String passwordHash) {
    UUID id = UUID.randomUUID();
    db.sql("INSERT INTO users(id,tenant_id,email,password_hash,full_name,phone,role,must_change_password) VALUES (:id,:t,:e,:p,:n,:ph,'OWNER',true)")
        .param("id", id).param("t", tenantId).param("e", email).param("p", passwordHash).param("n", name).param("ph", phone).update();
    return id;
  }
  @Override public Optional<Info> find(UUID tenantId) {
    return db.sql("SELECT id,name,status,contact_name,contact_email,contact_phone,created_at,deactivated_reason FROM tenants WHERE id=:id").param("id", tenantId)
        .query((r, i) -> new Info(r.getObject("id", UUID.class), r.getString("name"), r.getString("status"), r.getString("contact_name"), r.getString("contact_email"), r.getString("contact_phone"),
            r.getObject("created_at", OffsetDateTime.class).toInstant(), r.getString("deactivated_reason"))).optional();
  }
  @Override public boolean decide(UUID tenantId, String status, String note) {
    return db.sql("UPDATE tenants SET status=:s, decided_at=now(), decision_note=:n, updated_at=now() WHERE id=:id").param("s", status).param("n", note).param("id", tenantId).update() == 1;
  }
  @Override public List<OutletInfo> outlets(UUID tenantId) {
    return db.sql("SELECT id,name,timezone,status FROM outlets WHERE tenant_id=:t ORDER BY created_at").param("t", tenantId)
        .query((r, i) -> new OutletInfo(r.getObject("id", UUID.class), r.getString("name"), r.getString("timezone"), r.getString("status"))).list();
  }
  @Override public Map<String, Integer> activeUsersByRole(UUID tenantId) {
    var out = new LinkedHashMap<String, Integer>();
    db.sql("SELECT role, count(*) AS n FROM users WHERE tenant_id=:t AND status='ACTIVE' GROUP BY role ORDER BY role").param("t", tenantId)
        .query().listOfRows().forEach(r -> out.put((String) r.get("role"), ((Number) r.get("n")).intValue()));
    return out;
  }
}
