package app.galla.outlet;
import app.galla.outlet.OutletSettings.*;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
@Repository
class JdbcOutletRepository implements OutletRepository {
  private static final String COLS = "id, code, name, address_line1, address_line2, city, state, postal_code, phone, email, tax_registration_no, license_no, bill_header, bill_footer, eod_email_enabled, to_char(eod_email_time, 'HH24:MI') AS eod_time, array_to_string(eod_email_recipients, ',') AS eod_recipients, legal_name, state_code, pan, registration_type, document_title, print_hsn, place_of_supply_mode, bill_language, version";
  private static final RowMapper<View> MAP = (r, i) -> new View(r.getObject("id", UUID.class), r.getString("code"), r.getString("name"), r.getString("address_line1"), r.getString("address_line2"), r.getString("city"),
      r.getString("state"), r.getString("postal_code"), r.getString("phone"), r.getString("email"), r.getString("tax_registration_no"), r.getString("license_no"), r.getString("bill_header"), r.getString("bill_footer"), r.getBoolean("eod_email_enabled"), r.getString("eod_time"),
      r.getString("eod_recipients") == null || r.getString("eod_recipients").isEmpty() ? List.of() : List.of(r.getString("eod_recipients").split(",")), r.getString("legal_name"), r.getString("state_code"), r.getString("pan"), r.getString("registration_type"), r.getString("document_title"), r.getBoolean("print_hsn"), r.getString("place_of_supply_mode"), r.getString("bill_language"), r.getLong("version"));
  private final JdbcClient db;
  JdbcOutletRepository(JdbcClient db) { this.db = db; }
  @Override public UUID create(UUID t, String name, String city, String phone) {
    int n = db.sql("SELECT count(*) FROM outlets WHERE tenant_id=:t").param("t", t).query(Integer.class).single() + 1;
    while (db.sql("SELECT count(*) FROM outlets WHERE tenant_id=:t AND code=:c").param("t", t).param("c", "OUT" + n).query(Integer.class).single() > 0) n++;
    return db.sql("""
      INSERT INTO outlets(tenant_id,code,name,city,phone,country_code,timezone,currency_code,currency_symbol,prices_include_tax,fiscal_year_start_month,state,legal_name,registration_type)
      SELECT tenant_id,:code,:name,NULLIF(:city,''),NULLIF(:phone,''),country_code,timezone,currency_code,currency_symbol,prices_include_tax,fiscal_year_start_month,state,legal_name,registration_type
      FROM outlets WHERE tenant_id=:t ORDER BY created_at LIMIT 1 RETURNING id""")
      .param("t", t).param("code", "OUT" + n).param("name", name.trim()).param("city", city == null ? "" : city.trim()).param("phone", phone == null ? "" : phone.trim()).query(UUID.class).single();
  }
  @Override public Optional<View> find(UUID t, UUID id) { return db.sql("SELECT " + COLS + " FROM outlets WHERE tenant_id=:t AND id=:id").param("t", t).param("id", id).query(MAP).optional(); }
  /** CASE WHEN param IS NULL keeps the old value; an empty string clears (NULLIF). */
  @Override public Optional<View> update(UUID t, UUID id, Patch p) {
    return db.sql("""
      UPDATE outlets SET name=coalesce(:name,name),
        address_line1=CASE WHEN CAST(:a1 AS text) IS NULL THEN address_line1 ELSE NULLIF(:a1,'') END, address_line2=CASE WHEN CAST(:a2 AS text) IS NULL THEN address_line2 ELSE NULLIF(:a2,'') END,
        city=CASE WHEN CAST(:city AS text) IS NULL THEN city ELSE NULLIF(:city,'') END, state=CASE WHEN CAST(:state AS text) IS NULL THEN state ELSE NULLIF(:state,'') END,
        postal_code=CASE WHEN CAST(:pin AS text) IS NULL THEN postal_code ELSE NULLIF(:pin,'') END, phone=CASE WHEN CAST(:phone AS text) IS NULL THEN phone ELSE NULLIF(:phone,'') END,
        email=CASE WHEN CAST(:email AS text) IS NULL THEN email ELSE NULLIF(:email,'') END,
        tax_registration_no=CASE WHEN CAST(:gstin AS text) IS NULL THEN tax_registration_no ELSE NULLIF(:gstin,'') END,
        tax_registration_label=CASE WHEN CAST(:gstin AS text) IS NULL THEN tax_registration_label WHEN :gstin='' THEN NULL ELSE 'GSTIN' END,
        license_no=CASE WHEN CAST(:fssai AS text) IS NULL THEN license_no ELSE NULLIF(:fssai,'') END,
        license_label=CASE WHEN CAST(:fssai AS text) IS NULL THEN license_label WHEN :fssai='' THEN NULL ELSE 'FSSAI' END,
        bill_header=CASE WHEN CAST(:hdr AS text) IS NULL THEN bill_header ELSE NULLIF(:hdr,'') END, bill_footer=CASE WHEN CAST(:ftr AS text) IS NULL THEN bill_footer ELSE NULLIF(:ftr,'') END,
        eod_email_enabled=coalesce(CAST(:eodOn AS boolean), eod_email_enabled),
        eod_email_time=CASE WHEN CAST(:eodTime AS text) IS NULL THEN eod_email_time ELSE CAST(NULLIF(:eodTime,'') AS time) END,
        eod_email_recipients=CASE WHEN CAST(:eodTo AS text) IS NULL THEN eod_email_recipients ELSE coalesce(string_to_array(NULLIF(:eodTo,''), ','), '{}') END,
        gstin=CASE WHEN CAST(:gstin AS text) IS NULL THEN gstin ELSE NULLIF(:gstin,'') END,
        legal_name=CASE WHEN CAST(:legal AS text) IS NULL THEN legal_name ELSE NULLIF(:legal,'') END,
        state_code=CASE WHEN CAST(:sc AS text) IS NULL THEN state_code ELSE NULLIF(:sc,'') END,
        pan=CASE WHEN CAST(:pan AS text) IS NULL THEN pan ELSE NULLIF(:pan,'') END,
        registration_type=coalesce(CAST(:reg AS text), registration_type), document_title=coalesce(CAST(:title AS text), document_title),
        print_hsn=coalesce(CAST(:hsn AS boolean), print_hsn), place_of_supply_mode=coalesce(CAST(:pos AS text), place_of_supply_mode), bill_language=coalesce(CAST(:lang AS text), bill_language),
        version=version+1, updated_at=now()
      WHERE tenant_id=:t AND id=:id AND version=:v RETURNING """ + " " + COLS)
      .param("name", p.name() == null ? null : p.name().trim()).param("a1", p.addressLine1()).param("a2", p.addressLine2()).param("city", p.city()).param("state", p.state()).param("pin", p.postalCode())
      .param("phone", p.phone()).param("email", p.email()).param("gstin", p.gstin()).param("fssai", p.fssai()).param("eodOn", p.eodEmailEnabled()).param("eodTime", p.eodEmailTime()).param("eodTo", p.eodEmailRecipients() == null ? null : String.join(",", p.eodEmailRecipients().stream().map(x -> x.trim().toLowerCase()).toList()))
      .param("legal", p.legalName()).param("sc", p.stateCode()).param("pan", p.pan()).param("reg", p.registrationType()).param("title", p.documentTitle()).param("hsn", p.printHsn())
      .param("pos", p.placeOfSupplyMode()).param("lang", p.billLanguage()).param("hdr", p.billHeader()).param("ftr", p.billFooter())
      .param("t", t).param("id", id).param("v", p.version()).query(MAP).optional();
  }
}
