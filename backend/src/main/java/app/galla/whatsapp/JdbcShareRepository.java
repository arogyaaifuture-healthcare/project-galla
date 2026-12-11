package app.galla.whatsapp;

import app.galla.whatsapp.WhatsappDtos.*;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcShareRepository implements ShareRepository {
  private final JdbcClient db;
  JdbcShareRepository(JdbcClient db) { this.db = db; }
  private static Instant at(java.sql.ResultSet r, String c) throws java.sql.SQLException { var t = r.getTimestamp(c); return t == null ? null : t.toInstant(); }
  private static final String OUTLET = "SELECT o.id, o.name, o.country_code, o.bill_share_link_days, o.address_line1, o.address_line2, o.city, o.state, o.postal_code, o.phone, o.tax_registration_label, o.tax_registration_no, o.license_label, o.license_no, o.currency_symbol FROM outlets o ";
  private static OutletFacts map(java.sql.ResultSet r, int i) throws java.sql.SQLException {
    return new OutletFacts(r.getObject("id", UUID.class), r.getString("name"), r.getString("country_code"), r.getInt("bill_share_link_days"), r.getString("address_line1"), r.getString("address_line2"), r.getString("city"),
        r.getString("state"), r.getString("postal_code"), r.getString("phone"), r.getString("tax_registration_label"), r.getString("tax_registration_no"), r.getString("license_label"), r.getString("license_no"), r.getString("currency_symbol"));
  }
  @Override public Optional<OutletFacts> outletOfBill(UUID t, UUID bill) {
    return db.sql(OUTLET + "JOIN bills b ON b.outlet_id=o.id WHERE b.id=:b AND b.tenant_id=:t AND o.tenant_id=:t").param("b", bill).param("t", t).query(JdbcShareRepository::map).optional();
  }
  @Override public Optional<OutletFacts> outlet(UUID t, UUID outlet) {
    return db.sql(OUTLET + "WHERE o.id=:o AND o.tenant_id=:t").param("o", outlet).param("t", t).query(JdbcShareRepository::map).optional();
  }
  @Override public UUID insertLink(UUID t, UUID bill, String hash, Instant exp, UUID user) {
    return db.sql("INSERT INTO bill_share_links(tenant_id, bill_id, token_hash, expires_at, created_by) VALUES (:t,:b,:h,:e,:u) RETURNING id")
        .param("t", t).param("b", bill).param("h", hash).param("e", Timestamp.from(exp)).param("u", user).query(UUID.class).single();
  }
  @Override public int revokeLinks(UUID t, UUID bill, Instant now) {
    return db.sql("UPDATE bill_share_links SET revoked_at=:n WHERE tenant_id=:t AND bill_id=:b AND revoked_at IS NULL").param("n", Timestamp.from(now)).param("t", t).param("b", bill).update();
  }
  @Override public Optional<LinkInfo> findLink(String hash) {
    return db.sql("SELECT id, tenant_id, bill_id, expires_at, revoked_at FROM bill_share_links WHERE token_hash=:h").param("h", hash)
        .query((r, i) -> new LinkInfo(r.getObject("id", UUID.class), r.getObject("tenant_id", UUID.class), r.getObject("bill_id", UUID.class), at(r, "expires_at"), at(r, "revoked_at"))).optional();
  }
  @Override public void touchLink(UUID id, Instant now) {
    db.sql("UPDATE bill_share_links SET last_viewed_at=:n, view_count=view_count+1 WHERE id=:i").param("n", Timestamp.from(now)).param("i", id).update();
  }
  @Override public Optional<String> newestConsent(UUID t, String phone, String purpose) {
    return db.sql("SELECT status FROM customer_consents WHERE tenant_id=:t AND phone_e164=:p AND channel='WHATSAPP' AND purpose=:u ORDER BY recorded_at DESC, id DESC LIMIT 1")
        .param("t", t).param("p", phone).param("u", purpose).query(String.class).optional();
  }
  @Override public void insertConsent(UUID t, UUID outlet, String phone, String purpose, String status, String method, String statement, UUID user) {
    db.sql("INSERT INTO customer_consents(tenant_id, outlet_id, phone_e164, channel, purpose, status, method, statement_shown, recorded_by) VALUES (:t,:o,:p,'WHATSAPP',:u,:s,:m,:st,:by)")
        .param("t", t).param("o", outlet).param("p", phone).param("u", purpose).param("s", status).param("m", method).param("st", statement).param("by", user).update();
  }
}
