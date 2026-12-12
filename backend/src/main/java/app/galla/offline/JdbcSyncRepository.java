package app.galla.offline;
import app.galla.offline.SyncDtos.*;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcSyncRepository implements SyncRepository {
  private final JdbcClient db;
  JdbcSyncRepository(JdbcClient db) { this.db = db; }
  private static Timestamp ts(Instant i) { return i == null ? null : Timestamp.from(i); }
  private static Instant at(java.sql.ResultSet r, String c) throws java.sql.SQLException { var t = r.getTimestamp(c); return t == null ? null : t.toInstant(); }

  // ---- commands
  private static final String CMD = "id, command_id, payload_hash, status, result::text AS result, error_code, device_id, device_seq";
  private static StoredCommand stored(java.sql.ResultSet r) throws java.sql.SQLException { return new StoredCommand(r.getObject("id", UUID.class), r.getObject("command_id", UUID.class), r.getString("payload_hash"), r.getString("status"), r.getString("result"), r.getString("error_code"), r.getObject("device_id", UUID.class), r.getLong("device_seq")); }
  @Override public Optional<StoredCommand> command(UUID t, UUID c) { return db.sql("SELECT " + CMD + " FROM sync_commands WHERE tenant_id=:t AND command_id=:c").param("t", t).param("c", c).query((r, i) -> stored(r)).optional(); }
  @Override public Optional<StoredCommand> commandById(UUID t, UUID id) { return db.sql("SELECT " + CMD + " FROM sync_commands WHERE tenant_id=:t AND id=:i").param("t", t).param("i", id).query((r, i) -> stored(r)).optional(); }
  @Override public UUID insertCommand(UUID t, UUID o, UUID d, CommandIn in, String hash, String payload, String status, String error) {
    return db.sql("""
        INSERT INTO sync_commands(tenant_id,outlet_id,device_id,command_id,device_seq,command_type,schema_version,aggregate_type,aggregate_id,depends_on_command_id,payload,payload_hash,status,error_code,client_created_at,attempts)
        VALUES (:t,:o,:d,:c,:s,:ty,:sv,'ORDER',:a,:dep,CAST(:p AS jsonb),:h,:st,:e,:cc,1) RETURNING id""")
        .param("t", t).param("o", o).param("d", d).param("c", in.commandId()).param("s", in.deviceSeq()).param("ty", in.type()).param("sv", in.schemaVersion()).param("a", in.aggregateId()).param("dep", in.dependsOn())
        .param("p", payload).param("h", hash).param("st", status).param("e", error).param("cc", ts(in.clientCreatedAt())).query(UUID.class).single();
  }
  @Override public void finishCommand(UUID id, String status, String result, String error, Instant now) {
    db.sql("UPDATE sync_commands SET status=:s, result=CAST(:r AS jsonb), error_code=:e, applied_at=CASE WHEN :s IN ('APPLIED','CONFLICT_FLAGGED') THEN CAST(:n AS timestamptz) ELSE NULL END WHERE id=:i")
        .param("s", status).param("r", result).param("e", error).param("n", ts(now)).param("i", id).update();
  }
  @Override public void rejectStored(UUID t, UUID o, UUID d, CommandIn in, String hash, String payload, String error) {
    var existing = command(t, in.commandId());
    if (existing.isPresent()) { db.sql("UPDATE sync_commands SET status='REJECTED', error_code=:e, attempts=attempts+1, applied_at=NULL WHERE id=:i").param("e", error).param("i", existing.get().id()).update(); return; }
    insertCommand(t, o, d, in, hash, payload, "REJECTED", error);
  }
  @Override public List<CommandView> commands(UUID t, UUID o, String status) {
    return db.sql("""
        SELECT c.id, c.command_id, c.device_id, d.name AS device_name, c.command_type, c.status, c.error_code, c.attempts, c.client_created_at, c.received_at, c.payload::text AS payload
        FROM sync_commands c JOIN devices d ON d.id=c.device_id WHERE c.tenant_id=:t AND c.outlet_id=:o AND (CAST(:s AS text) IS NULL OR c.status=:s) ORDER BY c.received_at DESC LIMIT 200""")
        .param("t", t).param("o", o).param("s", status).query((r, i) -> new CommandView(r.getObject("id", UUID.class), r.getObject("command_id", UUID.class), r.getObject("device_id", UUID.class), r.getString("device_name"), r.getString("command_type"),
            r.getString("status"), r.getString("error_code"), r.getInt("attempts"), at(r, "client_created_at"), at(r, "received_at"), r.getString("payload"))).list();
  }
  @Override public Optional<String> payloadOf(UUID t, UUID id) { return db.sql("SELECT payload::text FROM sync_commands WHERE tenant_id=:t AND id=:i").param("t", t).param("i", id).query(String.class).optional(); }

  // ---- applying an order
  @Override public void lockAggregate(UUID id) { db.sql("SELECT 1 FROM (SELECT pg_advisory_xact_lock(hashtextextended(:k, 0))) x").param("k", id.toString()).query(Integer.class).single(); }
  @Override public Optional<UUID> orderTenant(UUID order) { return db.sql("SELECT tenant_id FROM orders WHERE id=:i").param("i", order).query(UUID.class).optional(); }
  @Override public Optional<Integer> serverOrderNo(UUID t, UUID order) { return db.sql("SELECT order_no FROM orders WHERE id=:i AND tenant_id=:t").param("i", order).param("t", t).query(Integer.class).optional(); }
  @Override public boolean tableInOutlet(UUID t, UUID o, UUID table) { return db.sql("SELECT count(*) FROM dining_tables WHERE id=:x AND tenant_id=:t AND outlet_id=:o").param("x", table).param("t", t).param("o", o).query(Integer.class).single() > 0; }
  @Override public int insertOrder(UUID t, UUID o, UUID device, UUID by, OrderDoc d) {
    int no = db.sql("INSERT INTO order_counters(outlet_id,business_date,last_no) VALUES (:o,:d,1) ON CONFLICT (outlet_id,business_date) DO UPDATE SET last_no=order_counters.last_no+1 RETURNING last_no").param("o", o).param("d", d.businessDate()).query(Integer.class).single();
    db.sql("""
        INSERT INTO orders(id,tenant_id,outlet_id,order_no,business_date,order_type,table_id,notes,opened_by,created_at,origin_device_id,offline_created,client_created_at,synced_at,device_order_no)
        VALUES (:i,:t,:o,:n,:d,:ty,:tb,:no,:by,:ca,:dv,true,:ca,now(),:dn)""")
        .param("i", d.id()).param("t", t).param("o", o).param("n", no).param("d", d.businessDate()).param("ty", d.orderType()).param("tb", d.tableId()).param("no", d.notes()).param("by", by).param("ca", ts(d.createdAt()))
        .param("dv", device).param("dn", d.deviceOrderNo()).update();
    return no;
  }
  @Override public Optional<ActiveOrder> otherActiveOrderOnTable(UUID t, UUID table, UUID except) {
    return db.sql("SELECT id, coalesce(client_created_at, created_at) AS at FROM orders WHERE tenant_id=:t AND table_id=:x AND id<>:e AND status IN ('OPEN','BILLED') ORDER BY coalesce(client_created_at, created_at) LIMIT 1")
        .param("t", t).param("x", table).param("e", except).query((r, i) -> new ActiveOrder(r.getObject("id", UUID.class), at(r, "at"))).optional();
  }
  @Override public void flagAttention(UUID t, UUID order, String reason) { db.sql("UPDATE orders SET needs_attention=true, attention_reason=:r WHERE id=:i AND tenant_id=:t").param("r", reason).param("i", order).param("t", t).update(); }
  private Set<UUID> ids(String sql, UUID t, UUID x) { return new HashSet<>(db.sql(sql).param("t", t).param("x", x).query(UUID.class).list()); }
  @Override public Set<UUID> itemIds(UUID t, UUID order) { return ids("SELECT id FROM order_items WHERE tenant_id=:t AND order_id=:x", t, order); }
  @Override public void insertItem(UUID t, UUID order, ItemDoc i) {
    db.sql("""
        INSERT INTO order_items(id,tenant_id,order_id,menu_item_id,variant_id,name_snapshot,unit_price,quantity,tax_profile_id,station_id,notes,price_source,list_unit_price,created_at)
        VALUES (:i,:t,:o,:mi,:v,:n,:p,:q,:tp,:st,:no,'LIST',:lp,:ca)""")
        .param("i", i.id()).param("t", t).param("o", order).param("mi", i.menuItemId()).param("v", i.variantId()).param("n", i.name()).param("p", i.unitPrice()).param("q", i.quantity()).param("tp", i.taxProfileId())
        .param("st", i.stationId()).param("no", i.notes()).param("lp", i.listUnitPrice()).param("ca", ts(i.createdAt())).update();
    if (i.modifiers() != null) for (var m : i.modifiers())
      db.sql("INSERT INTO order_item_modifiers(order_item_id,modifier_id,name_snapshot,price) VALUES (:i,(SELECT id FROM modifiers WHERE id=:m AND tenant_id=:t),:n,:p)").param("i", i.id()).param("m", m.id()).param("t", t).param("n", m.name()).param("p", m.price()).update();
  }
  @Override public Set<UUID> kotIds(UUID t, UUID order) { return ids("SELECT id FROM kots WHERE tenant_id=:t AND order_id=:x", t, order); }
  @Override public void insertKot(UUID t, UUID o, UUID device, UUID by, UUID order, LocalDate date, KotDoc k) {
    int no = db.sql("INSERT INTO kot_counters(outlet_id,business_date,last_no) VALUES (:o,:d,1) ON CONFLICT (outlet_id,business_date) DO UPDATE SET last_no=kot_counters.last_no+1 RETURNING last_no").param("o", o).param("d", date).query(Integer.class).single();
    db.sql("""
        INSERT INTO kots(id,tenant_id,outlet_id,order_id,kot_no,business_date,station_id,created_by,created_at,origin_device_id,offline_created,client_created_at,synced_at,device_kot_no)
        VALUES (:i,:t,:o,:od,:n,:d,:st,:by,:ca,:dv,true,:ca,now(),:dn)""")
        .param("i", k.id()).param("t", t).param("o", o).param("od", order).param("n", no).param("d", date).param("st", k.stationId()).param("by", by).param("ca", ts(k.sentAt())).param("dv", device).param("dn", k.deviceKotNo()).update();
  }
  @Override public void assignKot(UUID t, UUID item, UUID kot) { db.sql("UPDATE order_items SET kot_id=:k WHERE id=:i AND tenant_id=:t AND kot_id IS NULL").param("k", kot).param("i", item).param("t", t).update(); }
  @Override public Set<UUID> billIds(UUID t, UUID order) { return ids("SELECT id FROM bills WHERE tenant_id=:t AND order_id=:x", t, order); }
  @Override public void insertBill(UUID t, UUID o, UUID device, UUID order, UUID by, BillDoc b) {
    db.sql("""
        INSERT INTO bills(id,tenant_id,outlet_id,order_id,series,fiscal_year,bill_seq,bill_number,status,prices_include_tax,currency_code,subtotal,discount_type,discount_value,discount_total,discount_reason,
          service_charge_total,tax_total,total_before_round_off,round_off,grand_total,amount_paid,customer_name,customer_phone,generated_by,generated_at,
          seller_legal_name,seller_gstin,seller_state_code,seller_fssai_licence_no,document_title,origin_device_id,offline_created,client_created_at,synced_at)
        VALUES (:i,:t,:o,:od,:se,:fy,:sq,:no,'GENERATED',:inc,(SELECT currency_code FROM outlets WHERE id=:o),:sub,:dt,:dv,:dtot,:dr,:sc,:tax,:bro,:ro,:gt,0,:cn,:cp,:by,:ga,
          (SELECT legal_name FROM outlets WHERE id=:o),(SELECT gstin FROM outlets WHERE id=:o),(SELECT state_code FROM outlets WHERE id=:o),(SELECT fssai_licence_no FROM outlets WHERE id=:o),(SELECT document_title FROM outlets WHERE id=:o),
          :dev,true,:ga,now())""")
        .param("i", b.id()).param("t", t).param("o", o).param("od", order).param("se", b.series()).param("fy", b.fiscalYear()).param("sq", b.seq()).param("no", b.billNumber()).param("inc", b.pricesIncludeTax()).param("sub", b.subtotal())
        .param("dt", b.discountType()).param("dv", b.discountValue()).param("dtot", b.discountTotal()).param("dr", b.discountReason()).param("sc", b.serviceChargeTotal()).param("tax", b.taxTotal()).param("bro", b.totalBeforeRoundOff())
        .param("ro", b.roundOff()).param("gt", b.grandTotal()).param("cn", b.customerName()).param("cp", b.customerPhone()).param("by", by).param("ga", ts(b.generatedAt())).param("dev", device).update();
    if (b.lines() != null) for (var l : b.lines()) {
      var id = db.sql("""
          INSERT INTO bill_lines(tenant_id,bill_id,line_no,line_type,order_item_id,name,quantity,unit_price,line_gross,discount_amount,taxable_amount,tax_amount,line_total,hsn_sac_code)
          VALUES (:t,:b,:n,:ty,:oi,:nm,:q,:up,:g,:d,:tx,:ta,:lt,(SELECT m.hsn_sac_code FROM order_items oi JOIN menu_items m ON m.id=oi.menu_item_id WHERE oi.id=:oi)) RETURNING id""")
          .param("t", t).param("b", b.id()).param("n", l.lineNo()).param("ty", l.type()).param("oi", l.orderItemId()).param("nm", l.name()).param("q", l.quantity()).param("up", l.unitPrice()).param("g", l.gross())
          .param("d", l.discount()).param("tx", l.taxable()).param("ta", l.tax()).param("lt", l.total()).query(UUID.class).single();
      if (l.taxes() != null) for (var p : l.taxes()) db.sql("INSERT INTO bill_line_taxes(bill_line_id,component_name,rate_percent,taxable_amount,tax_amount) VALUES (:l,:n,:r,:tx,:a)")
          .param("l", id).param("n", p.name()).param("r", p.ratePercent()).param("tx", l.taxable()).param("a", p.amount()).update();
    }
  }
  @Override public Set<UUID> paymentIds(UUID t, UUID bill) { return ids("SELECT id FROM payments WHERE tenant_id=:t AND bill_id=:x", t, bill); }
  @Override public void insertPayment(UUID t, UUID o, UUID device, UUID bill, UUID by, PaymentDoc p) {
    db.sql("""
        INSERT INTO payments(id,tenant_id,outlet_id,bill_id,method,amount,tendered_amount,change_amount,status,reference,created_by,created_at,confirmed_at,confirmed_by,origin_device_id,offline_created,client_created_at,synced_at,payment_account_id,shift_id,tip_amount)
        VALUES (:i,:t,:o,:b,:m,:a,:te,:c,'SUCCESS',:r,:by,:ca,:ca,:by,:dv,true,:ca,now(),CAST(:pa AS uuid),
          (SELECT s.id FROM cashier_shifts s WHERE s.tenant_id=:t AND s.outlet_id=:o AND s.cashier_id=:by AND s.opened_at <= :ca AND (s.closed_at IS NULL OR s.closed_at >= :ca) ORDER BY s.opened_at DESC LIMIT 1), :tip)""")
        .param("i", p.id()).param("t", t).param("o", o).param("b", bill).param("m", p.method()).param("a", p.amount()).param("te", p.tendered()).param("c", p.change()).param("r", p.reference()).param("by", by)
        .param("ca", ts(p.createdAt())).param("dv", device).param("pa", p.paymentAccountId()).param("tip", p.tip() == null || p.tip().signum() < 0 ? java.math.BigDecimal.ZERO : p.tip().setScale(2, java.math.RoundingMode.HALF_UP)).update();   // a tip is only stored, never part of the bill; a bad figure counts as no tip
  }
  @Override public BillTotals settleBill(UUID t, UUID bill, Instant lastPaymentAt) {
    var paid = db.sql("SELECT coalesce(sum(amount),0) FROM payments WHERE tenant_id=:t AND bill_id=:b AND status='SUCCESS'").param("t", t).param("b", bill).query(BigDecimal.class).single();
    var grand = db.sql("SELECT grand_total FROM bills WHERE id=:b AND tenant_id=:t").param("b", bill).param("t", t).query(BigDecimal.class).single();
    boolean covered = paid.compareTo(grand) >= 0;
    db.sql("UPDATE bills SET amount_paid=:p, status=CASE WHEN :c AND status<>'VOID' THEN 'PAID' ELSE status END, paid_at=CASE WHEN :c AND paid_at IS NULL THEN CAST(:at AS timestamptz) ELSE paid_at END, version=version+1 WHERE id=:b AND tenant_id=:t")
        .param("p", paid).param("c", covered).param("at", ts(lastPaymentAt)).param("b", bill).param("t", t).update();
    return new BillTotals(grand, paid);
  }
  @Override public void recomputeOrderStatus(UUID t, UUID order, Instant when) {
    var s = db.sql("""
        SELECT (SELECT count(*) FROM order_items WHERE order_id=:o AND tenant_id=:t AND status='ACTIVE') AS active,
               (SELECT count(DISTINCT oi.id) FROM order_items oi JOIN bill_lines bl ON bl.order_item_id=oi.id JOIN bills b ON b.id=bl.bill_id WHERE oi.order_id=:o AND oi.tenant_id=:t AND oi.status='ACTIVE' AND b.status<>'VOID') AS billed,
               (SELECT count(*) FROM bills WHERE order_id=:o AND tenant_id=:t AND status='GENERATED') AS unpaid,
               (SELECT status FROM orders WHERE id=:o AND tenant_id=:t) AS current""").param("o", order).param("t", t)
        .query((r, i) -> new int[] {r.getInt("active"), r.getInt("billed"), r.getInt("unpaid"), "CANCELLED".equals(r.getString("current")) ? 1 : 0}).single();
    if (s[3] == 1) return;
    String next = s[0] == 0 ? "OPEN" : s[1] == s[0] ? (s[2] == 0 ? "PAID" : "BILLED") : "OPEN";
    db.sql("UPDATE orders SET status=:s, updated_at=now(), version=version+1, closed_at=CASE WHEN :s='PAID' THEN CAST(:at AS timestamptz) ELSE NULL END WHERE id=:o AND tenant_id=:t AND status<>:s")
        .param("s", next).param("at", ts(when)).param("o", order).param("t", t).update();
  }
  @Override public boolean userInTenant(UUID t, UUID user) { return user != null && db.sql("SELECT count(*) FROM users WHERE id=:u AND tenant_id=:t").param("u", user).param("t", t).query(Integer.class).single() > 0; }
  @Override public Optional<MenuNow> menuNow(UUID t, UUID o, UUID item, UUID variant) {
    return db.sql("SELECT m.active, m.base_price, (SELECT v.price FROM item_variants v WHERE v.id=:v AND v.menu_item_id=m.id) AS vp FROM menu_items m WHERE m.id=:i AND m.tenant_id=:t AND m.outlet_id=:o")
        .param("v", variant).param("i", item).param("t", t).param("o", o).query((r, i) -> new MenuNow(r.getBoolean("active"), r.getBigDecimal("base_price"), r.getBigDecimal("vp"))).optional();
  }
  @Override public void insertConflict(UUID t, UUID o, UUID device, UUID command, UUID order, UUID bill, String type, String severity, String details) {
    db.sql("INSERT INTO sync_conflicts(tenant_id,outlet_id,device_id,command_id,order_id,bill_id,conflict_type,severity,details) VALUES (:t,:o,:d,:c,:od,:b,:ty,:sv,CAST(:de AS jsonb))")
        .param("t", t).param("o", o).param("d", device).param("c", command).param("od", order).param("b", bill).param("ty", type).param("sv", severity).param("de", details).update();
  }

  // ---- conflicts
  @Override public List<ConflictView> conflicts(UUID t, UUID o, String status) {
    return db.sql("""
        SELECT c.id, c.device_id, d.name AS device_name, c.order_id, c.bill_id, b.bill_number, c.conflict_type, c.severity, c.details::text AS details, c.status, c.resolution_note, c.created_at, c.resolved_at
        FROM sync_conflicts c LEFT JOIN devices d ON d.id=c.device_id LEFT JOIN bills b ON b.id=c.bill_id
        WHERE c.tenant_id=:t AND c.outlet_id=:o AND (CAST(:s AS text) IS NULL OR c.status=:s) ORDER BY c.created_at DESC LIMIT 200""")
        .param("t", t).param("o", o).param("s", status).query((r, i) -> new ConflictView(r.getObject("id", UUID.class), r.getObject("device_id", UUID.class), r.getString("device_name"), r.getObject("order_id", UUID.class), r.getObject("bill_id", UUID.class),
            r.getString("bill_number"), r.getString("conflict_type"), r.getString("severity"), r.getString("details"), r.getString("status"), r.getString("resolution_note"), at(r, "created_at"), at(r, "resolved_at"))).list();
  }
  @Override public boolean resolveConflict(UUID t, UUID id, UUID by, String note, Instant when) {
    return db.sql("UPDATE sync_conflicts SET status='RESOLVED', resolved_by=:b, resolved_at=:w, resolution_note=:n WHERE id=:i AND tenant_id=:t AND status<>'RESOLVED'").param("b", by).param("w", ts(when)).param("n", note.trim()).param("i", id).param("t", t).update() == 1;
  }
  @Override public boolean conflictExists(UUID t, UUID id) { return db.sql("SELECT count(*) FROM sync_conflicts WHERE id=:i AND tenant_id=:t").param("i", id).param("t", t).query(Integer.class).single() > 0; }

  // ---- bill numbers of a terminal's own series
  /** Makes sure the counter row exists. A series that was used before counters were kept starts from the highest number already stored. */
  private int lockedLast(UUID o, String series, String fy, UUID except) {
    db.sql("INSERT INTO bill_counters(outlet_id,series,fiscal_year,last_no) SELECT :o,:s,:f,coalesce(max(bill_seq),0) FROM bills WHERE outlet_id=:o AND series=:s AND fiscal_year=:f AND id<>:x ON CONFLICT (outlet_id,series,fiscal_year) DO NOTHING")
        .param("o", o).param("s", series).param("f", fy).param("x", except).update();
    return db.sql("SELECT last_no FROM bill_counters WHERE outlet_id=:o AND series=:s AND fiscal_year=:f FOR UPDATE").param("o", o).param("s", series).param("f", fy).query(Integer.class).single();
  }
  @Override public SeqResult registerSeq(UUID t, UUID o, UUID device, UUID bill, String series, String fy, int seq) {
    int last = lockedLast(o, series, fy, bill);
    if (seq == last + 1) { db.sql("UPDATE bill_counters SET last_no=:n WHERE outlet_id=:o AND series=:s AND fiscal_year=:f").param("n", seq).param("o", o).param("s", series).param("f", fy).update(); return SeqResult.IN_ORDER; }
    if (seq > last + 1) {
      db.sql("INSERT INTO bill_number_gaps(tenant_id,outlet_id,device_id,series,fiscal_year,from_seq,to_seq,cause) VALUES (:t,:o,:d,:s,:f,:a,:b,'NOT_YET_SYNCED')")
          .param("t", t).param("o", o).param("d", device).param("s", series).param("f", fy).param("a", last + 1).param("b", seq - 1).update();
      db.sql("UPDATE bill_counters SET last_no=:n WHERE outlet_id=:o AND series=:s AND fiscal_year=:f").param("n", seq).param("o", o).param("s", series).param("f", fy).update();
      return SeqResult.GAP_OPENED;
    }
    var gap = db.sql("SELECT id, from_seq, to_seq, status, device_id, cause, detected_at FROM bill_number_gaps WHERE outlet_id=:o AND series=:s AND fiscal_year=:f AND from_seq<=:q AND to_seq>=:q AND status<>'FILLED' FOR UPDATE")
        .param("o", o).param("s", series).param("f", fy).param("q", seq).query((r, i) -> new Object[] {r.getObject("id", UUID.class), r.getInt("from_seq"), r.getInt("to_seq"), r.getString("status"), r.getObject("device_id", UUID.class), r.getString("cause"), r.getTimestamp("detected_at")}).optional();
    if (gap.isEmpty()) return SeqResult.IN_ORDER;   // an older number that was never a gap (e.g. stored before gaps were tracked)
    var g = gap.get(); UUID id = (UUID) g[0]; int a = (Integer) g[1], b = (Integer) g[2];
    if ("EXPLAINED".equals(g[3])) return SeqResult.IN_EXPLAINED_GAP;
    if (a == b) db.sql("UPDATE bill_number_gaps SET status='FILLED', filled_at=now() WHERE id=:i").param("i", id).update();
    else if (seq == a) db.sql("UPDATE bill_number_gaps SET from_seq=:n WHERE id=:i").param("n", a + 1).param("i", id).update();
    else if (seq == b) db.sql("UPDATE bill_number_gaps SET to_seq=:n WHERE id=:i").param("n", b - 1).param("i", id).update();
    else {
      db.sql("UPDATE bill_number_gaps SET to_seq=:n WHERE id=:i").param("n", seq - 1).param("i", id).update();
      db.sql("INSERT INTO bill_number_gaps(tenant_id,outlet_id,device_id,series,fiscal_year,from_seq,to_seq,cause,detected_at) VALUES (:t,:o,:d,:s,:f,:a,:b,:c,:at)")
          .param("t", t).param("o", o).param("d", g[4]).param("s", series).param("f", fy).param("a", seq + 1).param("b", b).param("c", g[5]).param("at", g[6]).update();
    }
    return SeqResult.FILLED_GAP;
  }
  @Override public List<GapView> gaps(UUID t, UUID o, String status) {
    return db.sql("""
        SELECT g.id, g.device_id, d.name AS device_name, g.series, g.fiscal_year, g.from_seq, g.to_seq, g.cause, g.status, g.explanation, g.detected_at, g.explained_at
        FROM bill_number_gaps g LEFT JOIN devices d ON d.id=g.device_id
        WHERE g.tenant_id=:t AND g.outlet_id=:o AND (CAST(:s AS text) IS NULL OR g.status=:s) ORDER BY g.series, g.fiscal_year, g.from_seq LIMIT 200""")
        .param("t", t).param("o", o).param("s", status).query((r, i) -> new GapView(r.getObject("id", UUID.class), r.getObject("device_id", UUID.class), r.getString("device_name"), r.getString("series"), r.getString("fiscal_year"),
            r.getInt("from_seq"), r.getInt("to_seq"), r.getString("cause"), r.getString("status"), r.getString("explanation"), at(r, "detected_at"), at(r, "explained_at"))).list();
  }
  @Override public boolean explainGap(UUID t, UUID id, UUID by, String text, Instant when) {
    return db.sql("UPDATE bill_number_gaps SET status='EXPLAINED', explanation=:x, explained_by=:b, explained_at=:w WHERE id=:i AND tenant_id=:t AND status='OPEN'").param("x", text.trim()).param("b", by).param("w", ts(when)).param("i", id).param("t", t).update() == 1;
  }
  @Override public boolean gapExists(UUID t, UUID id) { return db.sql("SELECT count(*) FROM bill_number_gaps WHERE id=:i AND tenant_id=:t").param("i", id).param("t", t).query(Integer.class).single() > 0; }
  @Override public List<app.galla.offline.DeviceDtos.Resume> resumeAfterStorageLoss(UUID t, UUID o, UUID device, String series, int skip) {
    var reported = db.sql("SELECT last_reported_fiscal_year, last_reported_seq FROM devices WHERE id=:d").param("d", device).query((r, i) -> new Object[] {r.getString(1), r.getObject(2, Integer.class)}).single();
    var years = new java.util.TreeSet<String>(db.sql("SELECT DISTINCT fiscal_year FROM bills WHERE outlet_id=:o AND series=:s UNION SELECT fiscal_year FROM bill_counters WHERE outlet_id=:o AND series=:s").param("o", o).param("s", series).query(String.class).list());
    if (reported[0] != null) years.add((String) reported[0]);
    var out = new java.util.ArrayList<app.galla.offline.DeviceDtos.Resume>();
    for (var fy : years) {
      int last = lockedLast(o, series, fy, new UUID(0, 0));
      int heard = fy.equals(reported[0]) && reported[1] != null ? (Integer) reported[1] : 0;
      int resume = Math.max(last, heard) + skip + 1;
      if (resume - 1 >= last + 1) {
        db.sql("INSERT INTO bill_number_gaps(tenant_id,outlet_id,device_id,series,fiscal_year,from_seq,to_seq,cause) VALUES (:t,:o,:d,:s,:f,:a,:b,'STORAGE_LOST')").param("t", t).param("o", o).param("d", device).param("s", series).param("f", fy).param("a", last + 1).param("b", resume - 1).update();
        db.sql("UPDATE bill_counters SET last_no=:n WHERE outlet_id=:o AND series=:s AND fiscal_year=:f").param("n", resume - 1).param("o", o).param("s", series).param("f", fy).update();
      }
      out.add(new app.galla.offline.DeviceDtos.Resume(fy, resume));
    }
    return out;
  }
  @Override public Optional<String> userStatus(UUID t, UUID user) { return user == null ? Optional.empty() : db.sql("SELECT status FROM users WHERE id=:u AND tenant_id=:t").param("u", user).param("t", t).query(String.class).optional(); }
  @Override public List<UUID> inactiveUserIds(UUID t) { return db.sql("SELECT id FROM users WHERE tenant_id=:t AND status<>'ACTIVE'").param("t", t).query(UUID.class).list(); }
  @Override public boolean paymentAccountExists(UUID t, UUID o, UUID account) { return db.sql("SELECT count(*) FROM outlet_payment_accounts WHERE id=:a AND tenant_id=:t AND outlet_id=:o").param("a", account).param("t", t).param("o", o).query(Integer.class).single() > 0; }
  @Override public boolean shiftCoversPayment(UUID t, UUID o, UUID cashier, Instant at) {
    return db.sql("SELECT (NOT (SELECT shifts_required FROM outlets WHERE id=:o AND tenant_id=:t)) OR EXISTS (SELECT 1 FROM cashier_shifts s WHERE s.tenant_id=:t AND s.outlet_id=:o AND s.cashier_id=:c AND s.opened_at <= :a AND (s.closed_at IS NULL OR s.closed_at >= :a))")
        .param("t", t).param("o", o).param("c", cashier).param("a", java.sql.Timestamp.from(at)).query(Boolean.class).single();
  }
  @Override public boolean dayClosed(UUID t, UUID o, LocalDate date) { return db.sql("SELECT count(*) FROM day_closings WHERE tenant_id=:t AND outlet_id=:o AND business_date=:d AND status='CLOSED'").param("t", t).param("o", o).param("d", date).query(Integer.class).single() > 0; }
  @Override public long nextDeviceSeq(UUID device) { return db.sql("SELECT coalesce(max(device_seq),0)+1 FROM sync_commands WHERE device_id=:d").param("d", device).query(Long.class).single(); }

  @Override public List<app.galla.offline.DeviceDtos.DayNumbers> dayNumbers(UUID device) {
    return db.sql("""
        SELECT x.bd AS business_date, coalesce(max(x.o),0) AS order_no, coalesce(max(x.k),0) AS kot_no FROM (
          SELECT business_date AS bd, device_order_no AS o, NULL::int AS k FROM orders WHERE origin_device_id=:dv AND business_date >= current_date - 7
          UNION ALL SELECT business_date, NULL::int, device_kot_no FROM kots WHERE origin_device_id=:dv AND business_date >= current_date - 7) x
        GROUP BY x.bd ORDER BY x.bd""")
        .param("dv", device).query((r, i) -> new app.galla.offline.DeviceDtos.DayNumbers(r.getObject("business_date", LocalDate.class), r.getInt("order_no"), r.getInt("kot_no"))).list();
  }
}
