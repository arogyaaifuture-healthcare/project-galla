package app.galla.inventory;

import app.galla.inventory.InventoryDtos.*;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcInventoryRepository implements InventoryRepository {
  private final JdbcClient db;
  JdbcInventoryRepository(JdbcClient db) { this.db = db; }

  @Override public List<UnitView> units() {
    return db.sql("SELECT code, name, family, factor_to_base, base_code FROM inventory_units ORDER BY family, factor_to_base NULLS LAST, code")
        .query((r, i) -> new UnitView(r.getString(1), r.getString(2), r.getString(3), r.getBigDecimal(4), r.getString(5))).list();
  }
  @Override public Optional<UnitView> unit(String code) {
    return db.sql("SELECT code, name, family, factor_to_base, base_code FROM inventory_units WHERE code=:c").param("c", code)
        .query((r, i) -> new UnitView(r.getString(1), r.getString(2), r.getString(3), r.getBigDecimal(4), r.getString(5))).optional();
  }

  @Override public List<CategoryView> categories(UUID t) {
    return db.sql("SELECT id, name, sort_order, active FROM stock_categories WHERE tenant_id=:t ORDER BY sort_order, lower(name)").param("t", t)
        .query((r, i) -> new CategoryView(r.getObject(1, UUID.class), r.getString(2), r.getInt(3), r.getBoolean(4))).list();
  }
  @Override public CategoryView insertCategory(UUID t, String name, int sort) {
    return db.sql("INSERT INTO stock_categories(tenant_id,name,sort_order) VALUES (:t,:n,:s) RETURNING id, name, sort_order, active").param("t", t).param("n", name).param("s", sort)
        .query((r, i) -> new CategoryView(r.getObject(1, UUID.class), r.getString(2), r.getInt(3), r.getBoolean(4))).single();
  }
  @Override public boolean updateCategory(UUID t, UUID id, CategoryPatch p) {
    return db.sql("UPDATE stock_categories SET name=coalesce(:n,name), sort_order=coalesce(:s,sort_order), active=coalesce(:a,active) WHERE id=:i AND tenant_id=:t")
        .param("n", p.name(), java.sql.Types.VARCHAR).param("s", p.sortOrder(), java.sql.Types.INTEGER).param("a", p.active(), java.sql.Types.BOOLEAN).param("i", id).param("t", t).update() == 1;
  }
  @Override public boolean categoryExists(UUID t, UUID id) { return db.sql("SELECT count(*) FROM stock_categories WHERE id=:i AND tenant_id=:t").param("i", id).param("t", t).query(Integer.class).single() > 0; }
  @Override public boolean vendorExists(UUID t, UUID id) { return db.sql("SELECT count(*) FROM vendors WHERE id=:i AND tenant_id=:t").param("i", id).param("t", t).query(Integer.class).single() > 0; }

  private static final String VENDOR = "SELECT id, name, contact_person, phone, email, address, gstin, payment_terms_days, notes, active FROM vendors ";
  private static VendorView vendor(java.sql.ResultSet r, int i) throws java.sql.SQLException {
    return new VendorView(r.getObject(1, UUID.class), r.getString(2), r.getString(3), r.getString(4), r.getString(5), r.getString(6), r.getString(7), r.getInt(8), r.getString(9), r.getBoolean(10));
  }
  @Override public List<VendorView> vendors(UUID t) { return db.sql(VENDOR + "WHERE tenant_id=:t ORDER BY lower(name)").param("t", t).query(JdbcInventoryRepository::vendor).list(); }
  @Override public VendorView insertVendor(UUID t, VendorIn in) {
    return db.sql("INSERT INTO vendors(tenant_id,name,contact_person,phone,email,address,gstin,payment_terms_days,notes) VALUES (:t,:n,:c,:p,:e,:a,:g,:d,:o) RETURNING id, name, contact_person, phone, email, address, gstin, payment_terms_days, notes, active")
        .param("t", t).param("n", in.name().trim()).param("c", in.contactPerson()).param("p", in.phone()).param("e", in.email()).param("a", in.address()).param("g", blank(in.gstin())).param("d", in.paymentTermsDays() == null ? 0 : in.paymentTermsDays()).param("o", in.notes())
        .query(JdbcInventoryRepository::vendor).single();
  }
  @Override public boolean updateVendor(UUID t, UUID id, VendorPatch p) {
    return db.sql("UPDATE vendors SET name=coalesce(:n,name), contact_person=coalesce(:c,contact_person), phone=coalesce(:p,phone), email=coalesce(:e,email), address=coalesce(:a,address), gstin=coalesce(:g,gstin), payment_terms_days=coalesce(:d,payment_terms_days), notes=coalesce(:o,notes), active=coalesce(:x,active), updated_at=now(), version=version+1 WHERE id=:i AND tenant_id=:t")
        .param("n", trim(p.name()), java.sql.Types.VARCHAR).param("c", p.contactPerson(), java.sql.Types.VARCHAR).param("p", p.phone(), java.sql.Types.VARCHAR).param("e", p.email(), java.sql.Types.VARCHAR).param("a", p.address(), java.sql.Types.VARCHAR)
        .param("g", blank(p.gstin()), java.sql.Types.VARCHAR).param("d", p.paymentTermsDays(), java.sql.Types.INTEGER).param("o", p.notes(), java.sql.Types.VARCHAR).param("x", p.active(), java.sql.Types.BOOLEAN).param("i", id).param("t", t).update() == 1;
  }
  private static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }
  private static String trim(String s) { return s == null ? null : s.trim(); }

  private static final String ROWS = """
      SELECT i.id, i.name, i.sku, i.barcode, i.category_id, c.name AS category_name, i.item_kind, i.base_unit_code, i.purchase_unit_code, i.purchase_to_base, i.default_vendor_id, v.name AS vendor_name,
             coalesce(l.on_hand,0) AS on_hand, coalesce(l.avg_cost,0) AS avg_cost, coalesce(l.avg_cost_known,false) AS known, round(coalesce(l.on_hand,0) * coalesce(l.avg_cost,0), 2) AS value,
             coalesce(l.reorder_level_override, i.reorder_level) AS reorder, coalesce(l.par_level_override, i.par_level) AS par, i.track_stock, i.active, i.notes
      FROM stock_items i LEFT JOIN stock_levels l ON l.stock_item_id = i.id AND l.outlet_id = :o
      LEFT JOIN stock_categories c ON c.id = i.category_id LEFT JOIN vendors v ON v.id = i.default_vendor_id
      WHERE i.tenant_id = :t""";
  private static StockRow row(java.sql.ResultSet r, int n) throws java.sql.SQLException {
    var onHand = r.getBigDecimal("on_hand"); var reorder = r.getBigDecimal("reorder"); boolean track = r.getBoolean("track_stock");
    return new StockRow(r.getObject("id", UUID.class), r.getString("name"), r.getString("sku"), r.getString("barcode"), r.getObject("category_id", UUID.class), r.getString("category_name"), r.getString("item_kind"),
        r.getString("base_unit_code"), r.getString("purchase_unit_code"), r.getBigDecimal("purchase_to_base"), r.getObject("default_vendor_id", UUID.class), r.getString("vendor_name"), onHand, r.getBigDecimal("avg_cost"), r.getBoolean("known"),
        r.getBigDecimal("value"), reorder, r.getBigDecimal("par"), track && reorder.signum() > 0 && onHand.compareTo(reorder) <= 0, track && onHand.signum() < 0, track, r.getBoolean("active"), r.getString("notes"));
  }
  @Override public List<StockRow> rows(UUID t, UUID o, String q, boolean onlyLow, boolean inactive) {
    var sql = ROWS + (inactive ? "" : " AND i.active") + (q == null || q.isBlank() ? "" : " AND (i.name ILIKE :q OR i.sku ILIKE :q OR i.barcode = :b)")
        + (onlyLow ? " AND i.track_stock AND coalesce(l.reorder_level_override, i.reorder_level) > 0 AND coalesce(l.on_hand,0) <= coalesce(l.reorder_level_override, i.reorder_level)" : "") + " ORDER BY lower(i.name) LIMIT 1000";
    var st = db.sql(sql).param("o", o).param("t", t);
    if (q != null && !q.isBlank()) st = st.param("q", "%" + q.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%").param("b", q.trim());
    return st.query(JdbcInventoryRepository::row).list();
  }
  @Override public Optional<StockRow> row(UUID t, UUID o, UUID item) { return db.sql(ROWS + " AND i.id = :i").param("o", o).param("t", t).param("i", item).query(JdbcInventoryRepository::row).optional(); }
  @Override public Optional<Item> item(UUID t, UUID id) {
    return db.sql("SELECT id, name, base_unit_code, purchase_unit_code, purchase_to_base, track_stock, active FROM stock_items WHERE id=:i AND tenant_id=:t").param("i", id).param("t", t)
        .query((r, n) -> new Item(r.getObject(1, UUID.class), r.getString(2), r.getString(3), r.getString(4), r.getBigDecimal(5), r.getBoolean(6), r.getBoolean(7))).optional();
  }
  @Override public UUID insertItem(UUID t, ItemIn in, String kind, BigDecimal toBase, boolean track) {
    return db.sql("INSERT INTO stock_items(tenant_id,category_id,name,sku,barcode,item_kind,base_unit_code,purchase_unit_code,purchase_to_base,default_vendor_id,reorder_level,par_level,track_stock,notes) VALUES (:t,:c,:n,:s,:b,:k,:u,:p,:f,:v,:r,:a,:x,:o) RETURNING id")
        .param("t", t).param("c", in.categoryId()).param("n", in.name().trim()).param("s", blank(in.sku())).param("b", blank(in.barcode())).param("k", kind).param("u", in.baseUnit()).param("p", in.purchaseUnit()).param("f", toBase).param("v", in.vendorId())
        .param("r", in.reorderLevel() == null ? BigDecimal.ZERO : in.reorderLevel()).param("a", in.parLevel()).param("x", track).param("o", in.notes()).query(UUID.class).single();
  }
  @Override public boolean updateItem(UUID t, UUID id, ItemPatch p) {
    return db.sql("UPDATE stock_items SET name=coalesce(:n,name), sku=coalesce(:s,sku), barcode=coalesce(:b,barcode), category_id=coalesce(:c,category_id), default_vendor_id=coalesce(:v,default_vendor_id), reorder_level=coalesce(:r,reorder_level), par_level=coalesce(:a,par_level), track_stock=coalesce(:x,track_stock), active=coalesce(:y,active), notes=coalesce(:o,notes), updated_at=now(), version=version+1 WHERE id=:i AND tenant_id=:t")
        .param("n", trim(p.name()), java.sql.Types.VARCHAR).param("s", blank(p.sku()), java.sql.Types.VARCHAR).param("b", blank(p.barcode()), java.sql.Types.VARCHAR).param("c", p.categoryId(), java.sql.Types.OTHER).param("v", p.vendorId(), java.sql.Types.OTHER)
        .param("r", p.reorderLevel(), java.sql.Types.NUMERIC).param("a", p.parLevel(), java.sql.Types.NUMERIC).param("x", p.trackStock(), java.sql.Types.BOOLEAN).param("y", p.active(), java.sql.Types.BOOLEAN).param("o", p.notes(), java.sql.Types.VARCHAR).param("i", id).param("t", t).update() == 1;
  }

  @Override public boolean outletExists(UUID t, UUID o) { return db.sql("SELECT count(*) FROM outlets WHERE id=:o AND tenant_id=:t").param("o", o).param("t", t).query(Integer.class).single() > 0; }
  @Override public OutletClock clock(UUID t, UUID o) {
    return db.sql("SELECT timezone, day_start_hour FROM outlets WHERE id=:o AND tenant_id=:t").param("o", o).param("t", t).query((r, i) -> new OutletClock(r.getString(1), r.getInt(2))).single();
  }
  @Override public Level lockLevel(UUID t, UUID o, UUID item) {
    db.sql("INSERT INTO stock_levels(outlet_id, stock_item_id, tenant_id) VALUES (:o,:i,:t) ON CONFLICT DO NOTHING").param("o", o).param("i", item).param("t", t).update();
    return db.sql("SELECT on_hand, avg_cost, avg_cost_known, last_purchase_cost FROM stock_levels WHERE outlet_id=:o AND stock_item_id=:i AND tenant_id=:t FOR UPDATE").param("o", o).param("i", item).param("t", t)
        .query((r, n) -> new Level(r.getBigDecimal(1), r.getBigDecimal(2), r.getBoolean(3), r.getBigDecimal(4))).single();
  }
  @Override public boolean hasMovements(UUID o, UUID item) { return db.sql("SELECT count(*) FROM stock_movements WHERE outlet_id=:o AND stock_item_id=:i").param("o", o).param("i", item).query(Integer.class).single() > 0; }
  @Override public BigDecimal insertMovement(Movement m) {
    return db.sql("INSERT INTO stock_movements(id,tenant_id,outlet_id,stock_item_id,kind,quantity_base,unit_cost,cost_basis,occurred_at,business_date,actor_id,reason_code,note,ref_type,ref_id,dedupe_key) VALUES (:id,:t,:o,:i,:k,:q,:c,:b,:a,:d,:u,:r,:n,:rt,:ri,:dk) RETURNING line_value")
        .param("id", m.id()).param("t", m.tenant()).param("o", m.outlet()).param("i", m.item()).param("k", m.kind()).param("q", m.quantity()).param("c", m.unitCost()).param("b", m.costBasis()).param("a", Timestamp.from(m.at())).param("d", java.sql.Date.valueOf(m.businessDate()))
        .param("u", m.actor()).param("r", m.reason(), java.sql.Types.VARCHAR).param("n", m.note(), java.sql.Types.VARCHAR).param("rt", m.refType(), java.sql.Types.VARCHAR).param("ri", m.refId(), java.sql.Types.OTHER).param("dk", m.dedupeKey()).query(BigDecimal.class).single();
  }
  @Override public String nextNumber(UUID o, String kind) {
    long n = db.sql("INSERT INTO inventory_counters(outlet_id, kind, last_value) VALUES (:o,:k,1) ON CONFLICT (outlet_id, kind) DO UPDATE SET last_value = inventory_counters.last_value + 1 RETURNING last_value").param("o", o).param("k", kind).query(Long.class).single();
    return kind + "-" + String.format("%06d", n);
  }
  @Override public void insertAdjustment(UUID id, UUID t, UUID o, String number, String kind, UUID item, BigDecimal qty, String reason, String note, BigDecimal value, boolean needs, UUID approvedBy, UUID movementId, UUID by) {
    db.sql("INSERT INTO stock_adjustments(id,tenant_id,outlet_id,adjustment_number,kind,stock_item_id,quantity_base,reason_code,note,value_amount,requires_approval,approved_by,movement_id,created_by) VALUES (:id,:t,:o,:no,:k,:i,:q,:r,:n,:v,:ra,:ab,:mv,:by)")
        .param("id", id).param("t", t).param("o", o).param("no", number).param("k", kind).param("i", item).param("q", qty).param("r", reason).param("n", note, java.sql.Types.VARCHAR).param("v", value).param("ra", needs).param("ab", approvedBy, java.sql.Types.OTHER).param("mv", movementId).param("by", by).update();
  }
  @Override public List<AdjustmentView> adjustments(UUID t, UUID o, int limit) {
    return db.sql("SELECT a.id, a.adjustment_number, a.kind, a.stock_item_id, i.name, i.base_unit_code, a.quantity_base, a.reason_code, a.note, a.value_amount, a.created_at FROM stock_adjustments a JOIN stock_items i ON i.id=a.stock_item_id WHERE a.tenant_id=:t AND a.outlet_id=:o ORDER BY a.created_at DESC LIMIT :l")
        .param("t", t).param("o", o).param("l", limit).query((r, n) -> new AdjustmentView(r.getObject(1, UUID.class), r.getString(2), r.getString(3), r.getObject(4, UUID.class), r.getString(5), r.getString(6), r.getBigDecimal(7), r.getString(8), r.getString(9), r.getBigDecimal(10), r.getTimestamp(11).toInstant())).list();
  }
  @Override public List<MovementView> movements(UUID t, UUID o, UUID item, int limit) {
    return db.sql("SELECT id, kind, quantity_base, unit_cost, cost_basis, line_value, occurred_at, business_date, reason_code, note FROM stock_movements WHERE tenant_id=:t AND outlet_id=:o AND stock_item_id=:i ORDER BY occurred_at DESC, recorded_at DESC LIMIT :l")
        .param("t", t).param("o", o).param("i", item).param("l", limit).query((r, n) -> new MovementView(r.getObject(1, UUID.class), r.getString(2), r.getBigDecimal(3), r.getBigDecimal(4), r.getString(5), r.getBigDecimal(6), r.getTimestamp(7).toInstant(), r.getDate(8).toLocalDate(), r.getString(9), r.getString(10))).list();
  }
  @Override public SettingsView settings(UUID t, UUID o) {
    return db.sql("SELECT negative_stock_policy, wastage_approval_threshold FROM inventory_settings WHERE outlet_id=:o AND tenant_id=:t").param("o", o).param("t", t)
        .query((r, n) -> new SettingsView(r.getString(1), r.getBigDecimal(2))).optional().orElse(new SettingsView("ALLOW", new BigDecimal("500.00")));
  }
  @Override public void saveSettings(UUID t, UUID o, SettingsIn in) {
    db.sql("INSERT INTO inventory_settings(outlet_id, tenant_id, negative_stock_policy, wastage_approval_threshold) VALUES (:o,:t,:p,:w) ON CONFLICT (outlet_id) DO UPDATE SET negative_stock_policy=:p, wastage_approval_threshold=:w, updated_at=now()")
        .param("o", o).param("t", t).param("p", in.negativeStockPolicy()).param("w", in.wastageApprovalThreshold()).update();
  }
}
