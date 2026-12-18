package app.galla.ordering;
import app.galla.common.Money;
import app.galla.ordering.OrderDtos.*;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcOrderRepository implements OrderRepository {
  private final JdbcClient db;
  JdbcOrderRepository(JdbcClient db) { this.db = db; }

  private static String plain(BigDecimal v) { return v.stripTrailingZeros().toPlainString(); }

  @Override public Optional<OutletClock> outletClock(UUID t, UUID o) {
    return db.sql("SELECT timezone, day_start_hour FROM outlets WHERE id=:o AND tenant_id=:t").param("o", o).param("t", t)
        .query((r, i) -> new OutletClock(r.getString("timezone"), r.getInt("day_start_hour"))).optional();
  }
  @Override public Optional<TableRow> table(UUID t, UUID id) {
    return db.sql("SELECT id, outlet_id, name, active FROM dining_tables WHERE id=:id AND tenant_id=:t").param("id", id).param("t", t)
        .query((r, i) -> new TableRow(r.getObject("id", UUID.class), r.getObject("outlet_id", UUID.class), r.getString("name"), r.getBoolean("active"))).optional();
  }
  @Override public boolean tableBusy(UUID t, UUID table) {
    return !db.sql("SELECT 1 FROM orders WHERE table_id=:x AND tenant_id=:t AND status IN ('OPEN','BILLED')").param("x", table).param("t", t).query().listOfRows().isEmpty();
  }
  @Override public int nextOrderNo(UUID o, LocalDate d) {
    return db.sql("INSERT INTO order_counters(outlet_id,business_date,last_no) VALUES (:o,:d,1) ON CONFLICT (outlet_id,business_date) DO UPDATE SET last_no=order_counters.last_no+1 RETURNING last_no")
        .param("o", o).param("d", d).query(Integer.class).single();
  }
  @Override public int nextKotNo(UUID o, LocalDate d) {
    return db.sql("INSERT INTO kot_counters(outlet_id,business_date,last_no) VALUES (:o,:d,1) ON CONFLICT (outlet_id,business_date) DO UPDATE SET last_no=kot_counters.last_no+1 RETURNING last_no")
        .param("o", o).param("d", d).query(Integer.class).single();
  }
  @Override public UUID insertPartnerOrder(UUID t, UUID o, int no, LocalDate d, String notes, UUID by, String partnerName, String externalRef) {
    return db.sql("INSERT INTO orders(id,tenant_id,outlet_id,order_no,business_date,order_type,notes,opened_by,order_source,partner_name,external_ref) VALUES (gen_random_uuid(),:t,:o,:n,:d,'DELIVERY',:no,:by,'PARTNER',:pn,:er) RETURNING id")
        .param("t", t).param("o", o).param("n", no).param("d", d).param("no", notes).param("by", by).param("pn", partnerName).param("er", externalRef).query(UUID.class).single();
  }
  @Override public UUID insertOrder(UUID t, UUID o, int no, LocalDate d, String type, UUID table, Integer guests, String notes, UUID by) {
    return db.sql("INSERT INTO orders(id,tenant_id,outlet_id,order_no,business_date,order_type,table_id,guest_count,notes,opened_by) VALUES (gen_random_uuid(),:t,:o,:n,:d,:ty,:tb,:g,:no,:by) RETURNING id")
        .param("t", t).param("o", o).param("n", no).param("d", d).param("ty", type).param("tb", table).param("g", guests).param("no", notes).param("by", by).query(UUID.class).single();
  }
  @Override public Optional<OrderRow> lockOrder(UUID t, UUID id) {
    return db.sql("SELECT id,outlet_id,order_no,business_date,order_type,table_id,status,version,order_source,(SELECT dt.area_id FROM dining_tables dt WHERE dt.id = orders.table_id) AS table_area_id FROM orders WHERE id=:id AND tenant_id=:t FOR UPDATE").param("id", id).param("t", t)
        .query((r, i) -> new OrderRow(r.getObject("id", UUID.class), r.getObject("outlet_id", UUID.class), r.getInt("order_no"), r.getObject("business_date", LocalDate.class),
            r.getString("order_type"), r.getObject("table_id", UUID.class), r.getString("status"), r.getLong("version"), r.getString("order_source"), r.getObject("table_area_id", UUID.class))).optional();
  }
  private static final String SUMMARY = """
      SELECT o.id, o.outlet_id, o.order_no, o.business_date, o.order_type, o.table_id, d.name AS table_name, o.status, o.guest_count, o.created_at, o.needs_attention, o.attention_reason,
        CASE WHEN o.device_order_no IS NULL THEN NULL ELSE (SELECT dv.series_code FROM devices dv WHERE dv.id=o.origin_device_id) || '-' || o.device_order_no END AS device_order_no,
        COALESCE((SELECT sum(CASE WHEN i.combo_role='COMPONENT' THEN i.fixed_line_amount ELSE round(i.unit_price*i.quantity, 2) END) FROM order_items i WHERE i.order_id=o.id AND i.status='ACTIVE'), 0) AS subtotal,
        (SELECT count(*) FROM order_items i WHERE i.order_id=o.id AND i.status='ACTIVE') AS item_count
      FROM orders o LEFT JOIN dining_tables d ON d.id=o.table_id """;
  private static OrderSummary summary(ResultSet r, int i) throws SQLException {
    return new OrderSummary(r.getObject("id", UUID.class), r.getObject("outlet_id", UUID.class), r.getInt("order_no"), r.getObject("business_date", LocalDate.class), r.getString("order_type"),
        r.getObject("table_id", UUID.class), r.getString("table_name"), r.getString("status"), (Integer) r.getObject("guest_count"), Money.round(r.getBigDecimal("subtotal")).toPlainString(),
        r.getInt("item_count"), r.getTimestamp("created_at").toInstant(), r.getString("device_order_no"), r.getBoolean("needs_attention"), r.getString("attention_reason"));
  }
  @Override public Optional<OrderSummary> summary(UUID t, UUID id) {
    return db.sql(SUMMARY + " WHERE o.tenant_id=:t AND o.id=:id").param("t", t).param("id", id).query(JdbcOrderRepository::summary).optional();
  }
  @Override public long orderVersion(UUID t, UUID id) { return db.sql("SELECT version FROM orders WHERE id=:id AND tenant_id=:t").param("id", id).param("t", t).query(Long.class).single(); }
  @Override public List<OrderSummary> list(UUID t, UUID outlet, String status) {
    return db.sql(SUMMARY + " WHERE o.tenant_id=:t AND o.outlet_id=:o AND (CAST(:s AS text) IS NULL OR o.status=CAST(:s AS text)) ORDER BY o.created_at DESC LIMIT 300")
        .param("t", t).param("o", outlet).param("s", status).query(JdbcOrderRepository::summary).list();
  }
  @Override public String notes(UUID t, UUID id) { return db.sql("SELECT notes FROM orders WHERE id=:id AND tenant_id=:t").param("id", id).param("t", t).query(String.class).optional().orElse(null); }

  @Override public List<ItemView> items(UUID t, UUID order) {
    Map<UUID, List<ModifierView>> mods = new HashMap<>();
    db.sql("SELECT m.order_item_id, m.name_snapshot, m.price FROM order_item_modifiers m JOIN order_items i ON i.id=m.order_item_id WHERE i.order_id=:o AND i.tenant_id=:t ORDER BY m.name_snapshot")
        .param("o", order).param("t", t).query((r, i) -> {
          mods.computeIfAbsent(r.getObject("order_item_id", UUID.class), k -> new ArrayList<>()).add(new ModifierView(r.getString("name_snapshot"), Money.round(r.getBigDecimal("price")).toPlainString())); return 0; }).list();
    return db.sql("""
        SELECT i.id, i.menu_item_id, i.variant_id, i.name_snapshot, i.quantity, i.unit_price, i.notes, i.status, i.kot_id, k.kot_no, i.station_id, i.kitchen_status, i.price_rule_name, i.list_unit_price, i.is_open_item, i.combo_role, i.combo_parent_id, i.fixed_line_amount
        FROM order_items i LEFT JOIN kots k ON k.id=i.kot_id WHERE i.order_id=:o AND i.tenant_id=:t ORDER BY i.created_at, i.id""").param("o", order).param("t", t)
        .query((r, i) -> {
          var id = r.getObject("id", UUID.class); var q = r.getBigDecimal("quantity"); var p = r.getBigDecimal("unit_price");
          return new ItemView(id, r.getObject("menu_item_id", UUID.class), r.getObject("variant_id", UUID.class), r.getString("name_snapshot"), plain(q), Money.round(p).toPlainString(),
              Money.round("COMPONENT".equals(r.getString("combo_role")) ? r.getBigDecimal("fixed_line_amount") : p.multiply(q)).toPlainString(), r.getString("notes"), r.getString("status"), r.getObject("kot_id", UUID.class), (Integer) r.getObject("kot_no"),
              r.getObject("station_id", UUID.class), mods.getOrDefault(id, List.of()), r.getString("kitchen_status"), r.getString("price_rule_name"),
              r.getBigDecimal("list_unit_price") == null ? null : Money.round(r.getBigDecimal("list_unit_price")).toPlainString(),
              r.getBoolean("is_open_item"), r.getString("combo_role"), r.getObject("combo_parent_id", UUID.class));
        }).list();
  }
  @Override public List<KotView> kots(UUID t, UUID order) {
    Map<UUID, List<UUID>> byKot = new HashMap<>();
    db.sql("SELECT id, kot_id FROM order_items WHERE order_id=:o AND tenant_id=:t AND kot_id IS NOT NULL ORDER BY created_at, id").param("o", order).param("t", t)
        .query((r, i) -> { byKot.computeIfAbsent(r.getObject("kot_id", UUID.class), k -> new ArrayList<>()).add(r.getObject("id", UUID.class)); return 0; }).list();
    return db.sql("""
        SELECT k.id, k.kot_no, k.station_id, s.name AS station_name, k.status, k.created_at FROM kots k LEFT JOIN kitchen_stations s ON s.id=k.station_id
        WHERE k.order_id=:o AND k.tenant_id=:t ORDER BY k.kot_no""").param("o", order).param("t", t)
        .query((r, i) -> { var id = r.getObject("id", UUID.class);
          return new KotView(id, r.getInt("kot_no"), r.getObject("station_id", UUID.class), r.getString("station_name"), r.getString("status"), r.getTimestamp("created_at").toInstant(), byKot.getOrDefault(id, List.of())); }).list();
  }

  @Override public Optional<MenuRow> menuItem(UUID t, UUID outlet, UUID id) {
    return db.sql("SELECT id,category_id,name,base_price,tax_profile_id,station_id,available,active,item_kind FROM menu_items WHERE id=:id AND tenant_id=:t AND outlet_id=:o").param("id", id).param("t", t).param("o", outlet)
        .query((r, i) -> new MenuRow(r.getObject("id", UUID.class), r.getObject("category_id", UUID.class), r.getString("name"), r.getBigDecimal("base_price"), r.getObject("tax_profile_id", UUID.class), r.getObject("station_id", UUID.class),
            r.getBoolean("available"), r.getBoolean("active"), r.getString("item_kind"))).optional();
  }
  @Override public List<VariantRow> variants(UUID t, UUID item) {
    return db.sql("SELECT id,name,price FROM item_variants WHERE menu_item_id=:i AND tenant_id=:t AND active ORDER BY sort_order,name").param("i", item).param("t", t)
        .query((r, i) -> new VariantRow(r.getObject("id", UUID.class), r.getString("name"), r.getBigDecimal("price"))).list();
  }
  @Override public List<ModifierRow> modifiers(UUID t, UUID item) {
    return db.sql("""
        SELECT m.id, m.group_id, m.name, m.price, g.min_select, g.max_select FROM item_modifier_groups x
        JOIN modifier_groups g ON g.id=x.group_id AND g.active AND g.tenant_id=:t JOIN modifiers m ON m.group_id=g.id AND m.active
        WHERE x.menu_item_id=:i ORDER BY g.name, m.sort_order, m.name""").param("i", item).param("t", t)
        .query((r, i) -> new ModifierRow(r.getObject("id", UUID.class), r.getObject("group_id", UUID.class), r.getString("name"), r.getBigDecimal("price"), r.getInt("min_select"), r.getInt("max_select"))).list();
  }
  @Override public UUID insertItem(UUID t, UUID order, NewItem n, List<ModifierRow> chosen) {
    var id = db.sql("""
        INSERT INTO order_items(id,tenant_id,order_id,menu_item_id,variant_id,name_snapshot,unit_price,quantity,tax_profile_id,station_id,notes,price_source,list_unit_price,price_rule_id,price_rule_name,is_open_item,combo_role,combo_parent_id,fixed_line_amount)
        VALUES (gen_random_uuid(),:t,:o,:mi,:v,:n,:p,:q,:tp,:st,:no,:ps,:lp,:ri,:rn,:oi,:cr,:cp,:fa) RETURNING id""")
        .param("t", t).param("o", order).param("mi", n.menuItemId()).param("v", n.variantId()).param("n", n.name()).param("p", n.unitPrice()).param("q", n.quantity())
        .param("tp", n.taxProfileId()).param("st", n.stationId()).param("no", n.notes()).param("ps", n.priceSource()).param("lp", n.listUnitPrice()).param("ri", n.priceRuleId()).param("rn", n.priceRuleName())
        .param("oi", n.openItem()).param("cr", n.comboRole()).param("cp", n.comboParent()).param("fa", n.fixedAmount()).query(UUID.class).single();
    for (var m : chosen) db.sql("INSERT INTO order_item_modifiers(order_item_id,modifier_id,name_snapshot,price) VALUES (:i,:m,:n,:p)").param("i", id).param("m", m.id()).param("n", m.name()).param("p", m.price()).update();
    return id;
  }
  @Override public Optional<ItemRow> item(UUID t, UUID order, UUID item) {
    return db.sql("SELECT id,kot_id,status,combo_role FROM order_items WHERE id=:i AND order_id=:o AND tenant_id=:t").param("i", item).param("o", order).param("t", t)
        .query((r, i) -> new ItemRow(r.getObject("id", UUID.class), r.getObject("kot_id", UUID.class), r.getString("status"), r.getString("combo_role"))).optional();
  }
  @Override public boolean updateDraft(UUID t, UUID order, UUID item, BigDecimal qty, String notes) {
    return db.sql("UPDATE order_items SET quantity=coalesce(:q,quantity), notes=coalesce(:n,notes) WHERE id=:i AND order_id=:o AND tenant_id=:t AND kot_id IS NULL AND status='ACTIVE'")
        .param("q", qty).param("n", notes).param("i", item).param("o", order).param("t", t).update() == 1;
  }
  @Override public boolean deleteDraft(UUID t, UUID order, UUID item) {
    db.sql("DELETE FROM order_item_modifiers WHERE order_item_id IN (SELECT id FROM order_items WHERE id=:i AND order_id=:o AND tenant_id=:t AND kot_id IS NULL AND status='ACTIVE')").param("i", item).param("o", order).param("t", t).update();
    return db.sql("DELETE FROM order_items WHERE id=:i AND order_id=:o AND tenant_id=:t AND kot_id IS NULL AND status='ACTIVE'").param("i", item).param("o", order).param("t", t).update() == 1;
  }
  @Override public boolean itemOnActiveBill(UUID t, UUID item) {
    return !db.sql("SELECT 1 FROM bill_lines l JOIN bills b ON b.id=l.bill_id WHERE l.order_item_id=:i AND l.tenant_id=:t AND b.status<>'VOID'").param("i", item).param("t", t).query().listOfRows().isEmpty();
  }
  @Override public boolean hasActiveBill(UUID t, UUID order) {
    return !db.sql("SELECT 1 FROM bills WHERE order_id=:o AND tenant_id=:t AND status<>'VOID'").param("o", order).param("t", t).query().listOfRows().isEmpty();
  }
  @Override public boolean hasSentItems(UUID t, UUID order) {
    return !db.sql("SELECT 1 FROM order_items WHERE order_id=:o AND tenant_id=:t AND status='ACTIVE' AND kot_id IS NOT NULL").param("o", order).param("t", t).query().listOfRows().isEmpty();
  }
  @Override public void cancelItem(UUID t, UUID item, String reason) {
    db.sql("UPDATE order_items SET status='CANCELLED', cancel_reason=:r WHERE id=:i AND tenant_id=:t").param("r", reason).param("i", item).param("t", t).update();
  }

  @Override public List<DraftRow> drafts(UUID t, UUID order) {
    return db.sql("SELECT id, station_id FROM order_items WHERE order_id=:o AND tenant_id=:t AND kot_id IS NULL AND status='ACTIVE' AND combo_role<>'HEADER' ORDER BY created_at, id").param("o", order).param("t", t)
        .query((r, i) -> new DraftRow(r.getObject("id", UUID.class), r.getObject("station_id", UUID.class))).list();
  }
  @Override public UUID insertKot(UUID t, UUID o, UUID order, int no, LocalDate d, UUID station, UUID by) {
    return db.sql("INSERT INTO kots(id,tenant_id,outlet_id,order_id,kot_no,business_date,station_id,created_by) VALUES (gen_random_uuid(),:t,:o,:od,:n,:d,:s,:by) RETURNING id")
        .param("t", t).param("o", o).param("od", order).param("n", no).param("d", d).param("s", station).param("by", by).query(UUID.class).single();
  }
  @Override public void assignKot(UUID t, List<UUID> items, UUID kot) {
    for (var id : items) db.sql("UPDATE order_items SET kot_id=:k WHERE id=:i AND tenant_id=:t").param("k", kot).param("i", id).param("t", t).update();
  }

  @Override public void setStatus(UUID t, UUID order, String status, String reason) {
    db.sql("""
        UPDATE orders SET status=:s, cancel_reason=coalesce(:r, cancel_reason), updated_at=now(), version=version+1,
          closed_at = CASE WHEN CAST(:s AS text) IN ('CANCELLED','PAID') THEN now() ELSE NULL END WHERE id=:o AND tenant_id=:t""")
        .param("s", status).param("r", reason).param("o", order).param("t", t).update();
  }
  @Override public void cancelAllLines(UUID t, UUID order, String reason) {
    db.sql("UPDATE order_items SET status='CANCELLED', cancel_reason=:r WHERE order_id=:o AND tenant_id=:t AND status='ACTIVE'").param("r", reason).param("o", order).param("t", t).update();
    db.sql("UPDATE kots SET status='CANCELLED' WHERE order_id=:o AND tenant_id=:t").param("o", order).param("t", t).update();
  }
  @Override public void moveToTable(UUID t, UUID order, UUID table) {
    db.sql("UPDATE orders SET table_id=:x, updated_at=now(), version=version+1 WHERE id=:o AND tenant_id=:t").param("x", table).param("o", order).param("t", t).update();
  }
  @Override public void moveActiveItems(UUID t, UUID from, UUID to) {
    db.sql("UPDATE order_items SET order_id=:to WHERE order_id=:f AND tenant_id=:t AND status='ACTIVE'").param("to", to).param("f", from).param("t", t).update();
  }
  @Override public Optional<Integer> orderNo(UUID t, UUID order) { return db.sql("SELECT order_no FROM orders WHERE id=:o AND tenant_id=:t").param("o", order).param("t", t).query(Integer.class).optional(); }

  @Override public List<ComboPart> comboParts(UUID t, UUID combo) {
    return db.sql("""
        SELECT c.component_item_id, c.component_variant_id, c.quantity, m.name, v.name AS variant_name, m.base_price, v.price AS variant_price, m.category_id, m.tax_profile_id, m.station_id, m.available, m.active
        FROM combo_components c JOIN menu_items m ON m.id=c.component_item_id LEFT JOIN item_variants v ON v.id=c.component_variant_id
        WHERE c.combo_item_id=:c AND c.tenant_id=:t ORDER BY c.sort_order, m.name, c.id""").param("c", combo).param("t", t)
        .query((r, i) -> new ComboPart(r.getObject("component_item_id", UUID.class), r.getObject("component_variant_id", UUID.class), r.getBigDecimal("quantity"), r.getString("name"), r.getString("variant_name"),
            r.getBigDecimal("base_price"), r.getBigDecimal("variant_price"), r.getObject("category_id", UUID.class), r.getObject("tax_profile_id", UUID.class), r.getObject("station_id", UUID.class), r.getBoolean("available"), r.getBoolean("active"))).list();
  }
  @Override public void linkComboHeaders(UUID t, UUID order) {
    db.sql("UPDATE order_items h SET kot_id=(SELECT c.kot_id FROM order_items c WHERE c.combo_parent_id=h.id AND c.kot_id IS NOT NULL ORDER BY c.created_at, c.id LIMIT 1) WHERE h.order_id=:o AND h.tenant_id=:t AND h.combo_role='HEADER' AND h.kot_id IS NULL AND h.status='ACTIVE'")
        .param("o", order).param("t", t).update();
  }
  @Override public boolean comboBilled(UUID t, UUID header) {
    return db.sql("SELECT count(*) FROM bill_lines l JOIN bills b ON b.id=l.bill_id JOIN order_items c ON c.id=l.order_item_id WHERE c.combo_parent_id=:h AND l.tenant_id=:t AND b.status<>'VOID'").param("h", header).param("t", t).query(Integer.class).single() > 0;
  }
  @Override public void deleteComboParts(UUID t, UUID header) { db.sql("DELETE FROM order_items WHERE combo_parent_id=:h AND tenant_id=:t AND kot_id IS NULL").param("h", header).param("t", t).update(); }
  @Override public void cancelComboParts(UUID t, UUID header, String reason) { db.sql("UPDATE order_items SET status='CANCELLED', cancel_reason=:r WHERE combo_parent_id=:h AND tenant_id=:t").param("r", reason).param("h", header).param("t", t).update(); }
  @Override public OpenItemRules openItemRules(UUID t, UUID outlet) {
    return db.sql("SELECT open_items_enabled, open_item_max_price FROM outlets WHERE id=:o AND tenant_id=:t").param("o", outlet).param("t", t).query((r, i) -> new OpenItemRules(r.getBoolean(1), r.getBigDecimal(2))).optional().orElse(new OpenItemRules(false, BigDecimal.ZERO));
  }
  @Override public boolean taxProfileExists(UUID t, UUID p) { return db.sql("SELECT count(*) FROM tax_profiles WHERE id=:p AND tenant_id=:t").param("p", p).param("t", t).query(Integer.class).single() > 0; }
  @Override public boolean stationInOutlet(UUID t, UUID o, UUID s) { return db.sql("SELECT count(*) FROM kitchen_stations WHERE id=:s AND outlet_id=:o AND tenant_id=:t").param("s", s).param("o", o).param("t", t).query(Integer.class).single() > 0; }
  @Override public boolean categoryInOutlet(UUID t, UUID o, UUID c) { return db.sql("SELECT count(*) FROM menu_categories WHERE id=:c AND outlet_id=:o AND tenant_id=:t").param("c", c).param("o", o).param("t", t).query(Integer.class).single() > 0; }
  @Override public Optional<OpenLine> openLine(UUID t, UUID order, UUID item) {
    return db.sql("SELECT id, name_snapshot, unit_price, tax_profile_id, station_id, is_open_item, status FROM order_items WHERE id=:i AND order_id=:o AND tenant_id=:t").param("i", item).param("o", order).param("t", t)
        .query((r, i) -> new OpenLine(r.getObject("id", UUID.class), r.getString("name_snapshot"), r.getBigDecimal("unit_price"), r.getObject("tax_profile_id", UUID.class), r.getObject("station_id", UUID.class), r.getBoolean("is_open_item"), r.getString("status"))).optional();
  }
  @Override public UUID insertMenuItem(UUID t, UUID o, UUID c, String name, BigDecimal price, UUID tax, UUID station) {
    return db.sql("INSERT INTO menu_items(tenant_id,outlet_id,category_id,name,base_price,tax_profile_id,station_id) VALUES (:t,:o,:c,:n,:p,:tp,:st) RETURNING id")
        .param("t", t).param("o", o).param("c", c).param("n", name).param("p", price).param("tp", tax).param("st", station).query(UUID.class).single();
  }
}
