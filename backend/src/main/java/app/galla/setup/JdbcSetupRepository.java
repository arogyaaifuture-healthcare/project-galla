package app.galla.setup;
import app.galla.setup.SetupDtos.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcSetupRepository implements SetupRepository {
  private final JdbcClient db;
  JdbcSetupRepository(JdbcClient db) { this.db = db; }

  private boolean exists(String sql, Object... named) {
    var s = db.sql(sql);
    for (int i = 0; i < named.length; i += 2) s = s.param((String) named[i], named[i + 1]);
    return !s.query().listOfRows().isEmpty();
  }
  @Override public boolean outletBelongsToTenant(UUID t, UUID o) { return exists("SELECT 1 FROM outlets WHERE id=:o AND tenant_id=:t", "o", o, "t", t); }

  // ---- tax profiles
  private List<TaxComponentView> components(UUID t, UUID p) {
    return db.sql("SELECT name, rate_percent FROM tax_components WHERE tenant_id=:t AND tax_profile_id=:p ORDER BY sort_order, name").param("t", t).param("p", p)
        .query((r, i) -> new TaxComponentView(r.getString("name"), r.getBigDecimal("rate_percent").stripTrailingZeros().toPlainString())).list();
  }
  private TaxProfileView profile(UUID t, java.sql.ResultSet r) throws java.sql.SQLException {
    var id = r.getObject("id", UUID.class); var comps = components(t, id);
    var total = BigDecimal.ZERO;
    for (var c : comps) total = total.add(new BigDecimal(c.ratePercent()));
    return new TaxProfileView(id, r.getString("name"), r.getBoolean("active"), total.stripTrailingZeros().toPlainString(), comps);
  }
  @Override public List<TaxProfileView> taxProfiles(UUID t) {
    return db.sql("SELECT id,name,active FROM tax_profiles WHERE tenant_id=:t ORDER BY name").param("t", t).query((r, i) -> profile(t, r)).list();
  }
  @Override public Optional<TaxProfileView> taxProfile(UUID t, UUID id) {
    return db.sql("SELECT id,name,active FROM tax_profiles WHERE tenant_id=:t AND id=:id").param("t", t).param("id", id).query((r, i) -> profile(t, r)).optional();
  }
  @Override public UUID createTaxProfile(UUID t, String name) {
    return db.sql("INSERT INTO tax_profiles(tenant_id,name) VALUES (:t,:n) RETURNING id").param("t", t).param("n", name).query(UUID.class).single();
  }
  @Override public boolean updateTaxProfile(UUID t, UUID id, String name, Boolean active) {
    return db.sql("UPDATE tax_profiles SET name=coalesce(:n,name), active=coalesce(:a,active), updated_at=now() WHERE id=:id AND tenant_id=:t")
        .param("n", name).param("a", active).param("id", id).param("t", t).update() == 1;
  }
  @Override public void replaceComponents(UUID t, UUID p, List<TaxComponentIn> comps) {
    db.sql("DELETE FROM tax_components WHERE tenant_id=:t AND tax_profile_id=:p").param("t", t).param("p", p).update();
    int n = 0;
    for (var c : comps) db.sql("INSERT INTO tax_components(tenant_id,tax_profile_id,name,rate_percent,sort_order) VALUES (:t,:p,:n,:r,:s)")
        .param("t", t).param("p", p).param("n", c.name().trim()).param("r", new BigDecimal(c.ratePercent())).param("s", n++).update();
  }

  @Override public Optional<BillingSettings> billingSettings(UUID t, UUID o) {
    return db.sql("SELECT prices_include_tax, round_off_mode, service_charge_percent, service_charge_tax_profile_id, cashier_discount_limit_percent, packaging_mode, packaging_flat_charge, packaging_order_types, packaging_tax_profile_id, nc_tax_mode, open_items_enabled, open_item_max_price, tips_enabled, shifts_required, credit_sales_enabled FROM outlets WHERE id=:o AND tenant_id=:t").param("o", o).param("t", t)
        .query((r, i) -> new BillingSettings(r.getBoolean("prices_include_tax"), r.getString("round_off_mode"), r.getBigDecimal("service_charge_percent").stripTrailingZeros().toPlainString(),
            r.getObject("service_charge_tax_profile_id", UUID.class), r.getBigDecimal("cashier_discount_limit_percent").stripTrailingZeros().toPlainString(),
            r.getString("packaging_mode"), r.getBigDecimal("packaging_flat_charge").toPlainString(), orderTypes(r), r.getObject("packaging_tax_profile_id", UUID.class),
            r.getString("nc_tax_mode"), r.getBoolean("open_items_enabled"), r.getBigDecimal("open_item_max_price").toPlainString(),
            r.getBoolean("tips_enabled"), r.getBoolean("shifts_required"), r.getBoolean("credit_sales_enabled"))).optional();
  }
  private static List<String> orderTypes(java.sql.ResultSet r) throws java.sql.SQLException { return List.of((String[]) r.getArray("packaging_order_types").getArray()); }
  @Override public void saveBillingSettings(UUID t, UUID o, BillingSettings s) {
    db.sql("UPDATE outlets SET prices_include_tax=:inc, round_off_mode=:ro, service_charge_percent=:sc, service_charge_tax_profile_id=:tp, cashier_discount_limit_percent=:cd, "
        + "packaging_mode=:pm, packaging_flat_charge=:pf, packaging_order_types=CAST(:po AS text[]), packaging_tax_profile_id=:ptp, nc_tax_mode=:nc, open_items_enabled=:oi, open_item_max_price=:om, "
        + "tips_enabled=:tips, shifts_required=:sr, credit_sales_enabled=:cs, updated_at=now() WHERE id=:o AND tenant_id=:t")
        .param("pm", s.packagingMode()).param("pf", new BigDecimal(s.packagingFlatCharge())).param("po", "{" + String.join(",", s.packagingOrderTypes()) + "}").param("ptp", s.packagingTaxProfileId())
        .param("nc", s.ncTaxMode()).param("oi", s.openItemsEnabled()).param("om", new BigDecimal(s.openItemMaxPrice())).param("tips", s.tipsEnabled()).param("sr", s.shiftsRequired()).param("cs", s.creditSalesEnabled())
        .param("inc", s.pricesIncludeTax()).param("ro", s.roundOffMode()).param("sc", new BigDecimal(s.serviceChargePercent())).param("tp", s.serviceChargeTaxProfileId())
        .param("cd", new BigDecimal(s.cashierDiscountLimitPercent())).param("o", o).param("t", t).update();
  }
  @Override public boolean taxProfileActive(UUID t, UUID id) { return exists("SELECT 1 FROM tax_profiles WHERE id=:i AND tenant_id=:t AND active", "i", id, "t", t); }

  // ---- stations
  private static StationView station(java.sql.ResultSet r, int i) throws java.sql.SQLException { return new StationView(r.getObject("id", UUID.class), r.getString("name"), r.getBoolean("active")); }
  @Override public List<StationView> stations(UUID t, UUID o) { return db.sql("SELECT id,name,active FROM kitchen_stations WHERE tenant_id=:t AND outlet_id=:o ORDER BY name").param("t", t).param("o", o).query(JdbcSetupRepository::station).list(); }
  @Override public StationView createStation(UUID t, UUID o, String name) {
    return db.sql("INSERT INTO kitchen_stations(tenant_id,outlet_id,name) VALUES (:t,:o,:n) RETURNING id,name,active").param("t", t).param("o", o).param("n", name).query(JdbcSetupRepository::station).single();
  }
  @Override public Optional<StationView> updateStation(UUID t, UUID id, String name, Boolean active) {
    return db.sql("UPDATE kitchen_stations SET name=coalesce(:n,name), active=coalesce(:a,active) WHERE id=:id AND tenant_id=:t RETURNING id,name,active")
        .param("n", name).param("a", active).param("id", id).param("t", t).query(JdbcSetupRepository::station).optional();
  }

  // ---- areas
  private static AreaView area(java.sql.ResultSet r, int i) throws java.sql.SQLException { return new AreaView(r.getObject("id", UUID.class), r.getString("name"), r.getInt("sort_order"), r.getBoolean("active")); }
  @Override public List<AreaView> areas(UUID t, UUID o) { return db.sql("SELECT id,name,sort_order,active FROM dining_areas WHERE tenant_id=:t AND outlet_id=:o ORDER BY sort_order,name").param("t", t).param("o", o).query(JdbcSetupRepository::area).list(); }
  @Override public AreaView createArea(UUID t, UUID o, String name, int sort) {
    return db.sql("INSERT INTO dining_areas(tenant_id,outlet_id,name,sort_order) VALUES (:t,:o,:n,:s) RETURNING id,name,sort_order,active").param("t", t).param("o", o).param("n", name).param("s", sort).query(JdbcSetupRepository::area).single();
  }
  @Override public Optional<AreaView> updateArea(UUID t, UUID id, String name, Integer sort, Boolean active) {
    return db.sql("UPDATE dining_areas SET name=coalesce(:n,name), sort_order=coalesce(:s,sort_order), active=coalesce(:a,active) WHERE id=:id AND tenant_id=:t RETURNING id,name,sort_order,active")
        .param("n", name).param("s", sort).param("a", active).param("id", id).param("t", t).query(JdbcSetupRepository::area).optional();
  }
  @Override public boolean areaInOutlet(UUID t, UUID o, UUID a) { return exists("SELECT 1 FROM dining_areas WHERE id=:a AND tenant_id=:t AND outlet_id=:o", "a", a, "t", t, "o", o); }

  // ---- tables (status derived from the open order, never stored)
  private static final String TABLE_SELECT = """
      SELECT d.id, d.area_id, d.name, d.capacity, d.sort_order, d.active,
             o.id AS order_id, o.status AS order_status
      FROM dining_tables d
      LEFT JOIN orders o ON o.table_id = d.id AND o.status IN ('OPEN','BILLED') """;
  private static TableView table(java.sql.ResultSet r, int i) throws java.sql.SQLException {
    var st = r.getString("order_status");
    return new TableView(r.getObject("id", UUID.class), r.getObject("area_id", UUID.class), r.getString("name"), r.getInt("capacity"), r.getInt("sort_order"), r.getBoolean("active"),
        st == null ? "FREE" : "OPEN".equals(st) ? "OCCUPIED" : "BILL_PENDING", r.getObject("order_id", UUID.class));
  }
  @Override public List<TableView> tables(UUID t, UUID o) {
    return db.sql(TABLE_SELECT + " WHERE d.tenant_id=:t AND d.outlet_id=:o ORDER BY d.sort_order, d.name").param("t", t).param("o", o).query(JdbcSetupRepository::table).list();
  }
  @Override public Optional<TableView> table(UUID t, UUID id) {
    return db.sql(TABLE_SELECT + " WHERE d.tenant_id=:t AND d.id=:id").param("t", t).param("id", id).query(JdbcSetupRepository::table).optional();
  }
  @Override public TableView createTable(UUID t, UUID o, UUID area, String name, int cap, int sort) {
    var id = db.sql("INSERT INTO dining_tables(tenant_id,outlet_id,area_id,name,capacity,sort_order) VALUES (:t,:o,:a,:n,:c,:s) RETURNING id")
        .param("t", t).param("o", o).param("a", area).param("n", name).param("c", cap).param("s", sort).query(UUID.class).single();
    return table(t, id).orElseThrow();
  }
  @Override public Optional<TableView> updateTable(UUID t, UUID id, String name, Integer cap, UUID area, Integer sort, Boolean active) {
    int n = db.sql("UPDATE dining_tables SET name=coalesce(:n,name), capacity=coalesce(:c,capacity), area_id=coalesce(:a,area_id), sort_order=coalesce(:s,sort_order), active=coalesce(:ac,active) WHERE id=:id AND tenant_id=:t")
        .param("n", name).param("c", cap).param("a", area).param("s", sort).param("ac", active).param("id", id).param("t", t).update();
    return n == 0 ? Optional.empty() : table(t, id);
  }
  @Override public Optional<UUID> tableOutlet(UUID t, UUID id) { return db.sql("SELECT outlet_id FROM dining_tables WHERE id=:id AND tenant_id=:t").param("id", id).param("t", t).query(UUID.class).optional(); }
  @Override public boolean tableHasOpenOrder(UUID t, UUID id) { return exists("SELECT 1 FROM orders WHERE table_id=:id AND tenant_id=:t AND status IN ('OPEN','BILLED')", "id", id, "t", t); }
}
