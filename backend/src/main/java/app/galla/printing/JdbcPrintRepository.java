package app.galla.printing;
import app.galla.printing.PrintDtos.*;
import app.galla.printing.PrintRepository.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcPrintRepository implements PrintRepository {
  private final JdbcClient db;
  JdbcPrintRepository(JdbcClient db) { this.db = db; }
  private static final String COLS = "id, outlet_id, name, purpose, paper_width_mm, connection, agent_id, device_address, station_id, code_page, opens_cash_drawer, active";
  private static final RowMapper<PrinterView> MAP = (r, i) -> new PrinterView(r.getObject("id", UUID.class), r.getObject("outlet_id", UUID.class), r.getString("name"), r.getString("purpose"), r.getInt("paper_width_mm"),
      r.getString("connection"), r.getObject("agent_id", UUID.class), r.getString("device_address"), r.getObject("station_id", UUID.class), r.getString("code_page"), r.getBoolean("opens_cash_drawer"), r.getBoolean("active"));

  @Override public boolean outletInTenant(UUID t, UUID o) { return db.sql("SELECT EXISTS (SELECT 1 FROM outlets WHERE tenant_id=:t AND id=:o)").param("t", t).param("o", o).query(Boolean.class).single(); }
  @Override public boolean stationInOutlet(UUID t, UUID o, UUID s) { return db.sql("SELECT EXISTS (SELECT 1 FROM kitchen_stations WHERE tenant_id=:t AND outlet_id=:o AND id=:s)").param("t", t).param("o", o).param("s", s).query(Boolean.class).single(); }
  @Override public boolean agentInOutlet(UUID t, UUID o, UUID a) { return db.sql("SELECT EXISTS (SELECT 1 FROM print_agents WHERE tenant_id=:t AND outlet_id=:o AND id=:a AND active)").param("t", t).param("o", o).param("a", a).query(Boolean.class).single(); }
  @Override public List<PrinterView> printers(UUID t, UUID o) { return db.sql("SELECT " + COLS + " FROM printers WHERE tenant_id=:t AND outlet_id=:o ORDER BY purpose, name").param("t", t).param("o", o).query(MAP).list(); }
  @Override public Optional<PrinterView> printer(UUID t, UUID id) { return db.sql("SELECT " + COLS + " FROM printers WHERE tenant_id=:t AND id=:id").param("t", t).param("id", id).query(MAP).optional(); }
  @Override public PrinterView insertPrinter(UUID t, PrinterIn in, String codePage) {
    return db.sql("INSERT INTO printers(tenant_id,outlet_id,name,purpose,paper_width_mm,connection,agent_id,device_address,station_id,code_page,opens_cash_drawer) VALUES (:t,:o,:n,:p,:w,:c,:a,NULLIF(:d,''),:s,:cp,:dr) RETURNING " + COLS)
        .param("t", t).param("o", in.outletId()).param("n", in.name().trim()).param("p", in.purpose()).param("w", Integer.parseInt(in.paperWidthMm())).param("c", in.connection()).param("a", in.agentId())
        .param("d", in.deviceAddress()).param("s", in.stationId()).param("cp", codePage).param("dr", Boolean.TRUE.equals(in.opensCashDrawer())).query(MAP).single();
  }
  @Override public Optional<PrinterView> updatePrinter(UUID t, UUID id, PrinterPatch p) {
    return db.sql("""
        UPDATE printers SET name=coalesce(:n,name), paper_width_mm=coalesce(CAST(:w AS int),paper_width_mm), agent_id=coalesce(:a,agent_id),
          device_address=CASE WHEN CAST(:d AS text) IS NULL THEN device_address ELSE NULLIF(:d,'') END, code_page=coalesce(:cp,code_page),
          opens_cash_drawer=coalesce(:dr,opens_cash_drawer), active=coalesce(:ac,active)
        WHERE tenant_id=:t AND id=:id RETURNING """ + " " + COLS)
        .param("n", p.name() == null ? null : p.name().trim()).param("w", p.paperWidthMm() == null ? null : Integer.parseInt(p.paperWidthMm())).param("a", p.agentId()).param("d", p.deviceAddress())
        .param("cp", p.codePage()).param("dr", p.opensCashDrawer()).param("ac", p.active()).param("t", t).param("id", id).query(MAP).optional();
  }
  @Override public Optional<PrinterView> defaultPrinter(UUID t, UUID o, String purpose, UUID station) {
    return db.sql("SELECT " + COLS + " FROM printers WHERE tenant_id=:t AND outlet_id=:o AND purpose=:p AND active AND (station_id IS NULL OR station_id=CAST(:s AS uuid)) ORDER BY (station_id IS NULL), name LIMIT 1")
        .param("t", t).param("o", o).param("p", purpose).param("s", station).query(MAP).optional();
  }
  @Override public UUID insertJob(UUID t, UUID o, UUID printer, String docType, UUID ref, byte[] payload) {
    return db.sql("INSERT INTO print_jobs(tenant_id,outlet_id,printer_id,doc_type,ref_id,payload) VALUES (:t,:o,:p,:d,:r,:b) RETURNING id")
        .param("t", t).param("o", o).param("p", printer).param("d", docType).param("r", ref).param("b", payload).query(UUID.class).single();
  }
  @Override public Optional<UUID> billOutlet(UUID t, UUID bill) { return db.sql("SELECT outlet_id FROM bills WHERE tenant_id=:t AND id=:b").param("t", t).param("b", bill).query(UUID.class).optional(); }

  private static OutletInfo outlet(java.sql.ResultSet r) throws java.sql.SQLException {
    var addr = new ArrayList<String>();
    for (String c : new String[] {"address_line1", "address_line2"}) if (r.getString(c) != null && !r.getString(c).isBlank()) addr.add(r.getString(c).trim());
    String cityLine = String.join(" ", java.util.stream.Stream.of(r.getString("city"), r.getString("state"), r.getString("postal_code")).filter(x -> x != null && !x.isBlank()).toList());
    if (!cityLine.isBlank()) addr.add(cityLine);
    return new OutletInfo(r.getObject("outlet_id", UUID.class), r.getString("outlet_name"), addr, r.getString("phone"), r.getString("currency_symbol") == null ? "Rs" : r.getString("currency_symbol").trim(), r.getString("bill_footer"), r.getString("timezone"));
  }
  @Override public Optional<BillMeta> billMeta(UUID t, UUID bill) {
    return db.sql("""
        SELECT ou.id AS outlet_id, ou.name AS outlet_name, ou.address_line1, ou.address_line2, ou.city, ou.state, ou.postal_code, ou.phone, ou.currency_symbol, ou.bill_footer, ou.timezone,
               d.name AS table_name, od.order_type, od.guest_count, u.full_name AS cashier
        FROM bills b JOIN orders od ON od.id=b.order_id JOIN outlets ou ON ou.id=b.outlet_id LEFT JOIN dining_tables d ON d.id=od.table_id LEFT JOIN users u ON u.id=b.generated_by
        WHERE b.tenant_id=:t AND b.id=:b""").param("t", t).param("b", bill)
        .query((r, i) -> new BillMeta(outlet(r), r.getString("table_name"), r.getString("order_type"), r.getObject("guest_count") == null ? null : String.valueOf(r.getInt("guest_count")), r.getString("cashier"))).optional();
  }
  @Override public Optional<KotMeta> kotMeta(UUID t, UUID kot) {
    var head = db.sql("""
        SELECT k.outlet_id, k.station_id, k.kot_no, ks.name AS station, od.order_no, d.name AS table_name, k.created_at, u.full_name AS captain, ou.timezone
        FROM kots k JOIN orders od ON od.id=k.order_id JOIN outlets ou ON ou.id=k.outlet_id LEFT JOIN kitchen_stations ks ON ks.id=k.station_id
          LEFT JOIN dining_tables d ON d.id=od.table_id LEFT JOIN users u ON u.id=od.opened_by
        WHERE k.tenant_id=:t AND k.id=:k""").param("t", t).param("k", kot)
        .query((r, i) -> new Object[] {r.getObject("outlet_id", UUID.class), r.getObject("station_id", UUID.class), r.getInt("kot_no"), r.getString("station"), r.getInt("order_no"), r.getString("table_name"),
            r.getTimestamp("created_at").toInstant(), r.getString("captain"), r.getString("timezone")}).optional();
    if (head.isEmpty()) return Optional.empty();
    var mods = new java.util.HashMap<UUID, List<String>>();
    db.sql("SELECT m.order_item_id, m.name_snapshot FROM order_item_modifiers m JOIN order_items i ON i.id=m.order_item_id WHERE i.tenant_id=:t AND i.kot_id=:k ORDER BY m.name_snapshot").param("t", t).param("k", kot)
        .query((r, i) -> { mods.computeIfAbsent(r.getObject("order_item_id", UUID.class), x -> new ArrayList<>()).add(r.getString("name_snapshot")); return 0; }).list();
    var lines = db.sql("SELECT id, quantity, name_snapshot, notes FROM order_items WHERE tenant_id=:t AND kot_id=:k AND status='ACTIVE' AND combo_role<>'HEADER' ORDER BY created_at, id").param("t", t).param("k", kot)
        .query((r, i) -> new KotLine(r.getBigDecimal("quantity").stripTrailingZeros().toPlainString(), r.getString("name_snapshot"), mods.getOrDefault(r.getObject("id", UUID.class), List.of()), r.getString("notes"))).list();
    var h = head.get();
    return Optional.of(new KotMeta((UUID) h[0], (UUID) h[1], (Integer) h[2], (String) h[3], (Integer) h[4], (String) h[5], (java.time.Instant) h[6], (String) h[7], (String) h[8], lines));
  }
}
