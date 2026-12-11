package app.galla.offline;
import app.galla.offline.BillingPackDtos.TaxPart;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcBillingPackRepository implements BillingPackRepository {
  private final JdbcClient db;
  JdbcBillingPackRepository(JdbcClient db) { this.db = db; }
  @Override public Optional<OutletSettings> settings(UUID t, UUID o) {
    return db.sql("SELECT timezone, day_start_hour, fiscal_year_start_month, prices_include_tax, round_off_mode, service_charge_percent, service_charge_tax_profile_id, cashier_discount_limit_percent, shifts_required, offline_max_hours FROM outlets WHERE id=:o AND tenant_id=:t")
        .param("o", o).param("t", t).query((r, i) -> new OutletSettings(r.getString("timezone"), r.getInt("day_start_hour"), r.getInt("fiscal_year_start_month"), r.getBoolean("prices_include_tax"), r.getString("round_off_mode"),
            r.getBigDecimal("service_charge_percent"), r.getObject("service_charge_tax_profile_id", UUID.class), r.getBigDecimal("cashier_discount_limit_percent"), r.getBoolean("shifts_required"), r.getInt("offline_max_hours"))).optional();
  }
  @Override public List<TaxPart> profileParts(UUID t, UUID p) {
    return db.sql("SELECT name, rate_percent FROM tax_components WHERE tenant_id=:t AND tax_profile_id=:p ORDER BY sort_order, name").param("t", t).param("p", p)
        .query((r, i) -> new TaxPart(r.getString("name"), r.getBigDecimal("rate_percent"))).list();
  }
  @Override public Map<UUID, List<TaxPart>> itemParts(UUID t, UUID o) {
    var out = new LinkedHashMap<UUID, List<TaxPart>>();
    db.sql("""
        SELECT m.id, c.name, c.rate_percent FROM menu_items m JOIN tax_components c ON c.tax_profile_id = m.tax_profile_id AND c.tenant_id = m.tenant_id
        WHERE m.tenant_id=:t AND m.outlet_id=:o AND m.active ORDER BY m.id, c.sort_order, c.name""").param("t", t).param("o", o)
        .query((r, i) -> { out.computeIfAbsent(r.getObject("id", UUID.class), k -> new ArrayList<>()).add(new TaxPart(r.getString("name"), r.getBigDecimal("rate_percent"))); return 0; }).list();
    return out;
  }

  @Override public List<BillingPackDtos.PackAccount> paymentAccounts(UUID t, UUID outlet) {
    return db.sql("SELECT id, label, vpa, payee_name, is_default FROM outlet_payment_accounts WHERE tenant_id=:t AND outlet_id=:o AND active AND vpa IS NOT NULL AND qr_mode='GENERATED' ORDER BY is_default DESC, label, id")
        .param("t", t).param("o", outlet).query((r, i) -> new BillingPackDtos.PackAccount(r.getObject("id", UUID.class), r.getString("label"), r.getString("vpa"), r.getString("payee_name"), r.getBoolean("is_default"))).list();
  }
  @Override public Optional<SubscriptionTimes> subscription(UUID t) {
    return db.sql("SELECT status, trial_ends_at, current_period_end, grace_days, cancel_at_period_end FROM subscriptions WHERE tenant_id=:t").param("t", t)
        .query((r, i) -> new SubscriptionTimes(r.getString("status"), at(r, "trial_ends_at"), at(r, "current_period_end"), r.getInt("grace_days"), r.getBoolean("cancel_at_period_end"))).optional();
  }
  private static java.time.Instant at(java.sql.ResultSet r, String c) throws java.sql.SQLException { var x = r.getTimestamp(c); return x == null ? null : x.toInstant(); }
}
