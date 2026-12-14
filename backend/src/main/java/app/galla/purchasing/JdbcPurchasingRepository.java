package app.galla.purchasing;

import app.galla.purchasing.PurchasingDtos.*;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcPurchasingRepository implements PurchasingRepository {
  private final JdbcClient db;
  JdbcPurchasingRepository(JdbcClient db) { this.db = db; }
  private static Instant ts(java.sql.ResultSet r, String c) throws java.sql.SQLException { var t = r.getTimestamp(c); return t == null ? null : t.toInstant(); }
  private static LocalDate d(java.sql.ResultSet r, String c) throws java.sql.SQLException { return r.getObject(c, LocalDate.class); }
  private static Timestamp t(Instant i) { return Timestamp.from(i); }

  // ---- purchase orders
  @Override public void insertPo(UUID id, UUID t, UUID o, UUID v, String number, LocalDate exp, String notes, BigDecimal total, UUID by) {
    db.sql("INSERT INTO purchase_orders(id,tenant_id,outlet_id,vendor_id,po_number,status,expected_date,notes,total_estimate,created_by) VALUES (:id,:t,:o,:v,:n,'DRAFT',:e,:no,:tot,:by)")
        .param("id", id).param("t", t).param("o", o).param("v", v).param("n", number).param("e", exp, java.sql.Types.DATE).param("no", notes, java.sql.Types.VARCHAR).param("tot", total).param("by", by).update();
  }
  @Override public void insertPoLine(UUID po, UUID item, BigDecimal qty, BigDecimal price) {
    db.sql("INSERT INTO purchase_order_lines(po_id,stock_item_id,ordered_qty,unit_price) VALUES (:p,:i,:q,:u)").param("p", po).param("i", item).param("q", qty).param("u", price).update();
  }
  @Override public void updatePoHeader(UUID id, UUID v, LocalDate exp, String notes, BigDecimal total) {
    db.sql("UPDATE purchase_orders SET vendor_id=:v, expected_date=:e, notes=:n, total_estimate=:t, version=version+1 WHERE id=:id").param("v", v).param("e", exp, java.sql.Types.DATE).param("n", notes, java.sql.Types.VARCHAR).param("t", total).param("id", id).update();
  }
  @Override public void deletePoLines(UUID po) { db.sql("DELETE FROM purchase_order_lines WHERE po_id=:p").param("p", po).update(); }
  @Override public Optional<PoView> po(UUID tenant, UUID id, boolean lock) {
    var head = db.sql("SELECT p.id, p.outlet_id, p.po_number, p.vendor_id, v.name AS vname, p.status, p.expected_date, p.notes, p.total_estimate, p.created_at, p.sent_at, p.cancelled_reason FROM purchase_orders p JOIN vendors v ON v.id=p.vendor_id WHERE p.id=:id AND p.tenant_id=:t" + (lock ? " FOR UPDATE OF p" : ""))
        .param("id", id).param("t", tenant).query((r, n) -> new Object[] {r.getObject(1, UUID.class), r.getObject(2, UUID.class), r.getString(3), r.getObject(4, UUID.class), r.getString(5), r.getString(6), d(r, "expected_date"), r.getString(8), r.getBigDecimal(9), ts(r, "created_at"), ts(r, "sent_at"), r.getString(12)}).optional();
    if (head.isEmpty()) return Optional.empty();
    var h = head.get();
    var lines = db.sql("SELECT l.id, l.stock_item_id, i.name, i.purchase_unit_code, l.ordered_qty, l.unit_price, l.received_qty, round(l.ordered_qty*l.unit_price,2) FROM purchase_order_lines l JOIN stock_items i ON i.id=l.stock_item_id WHERE l.po_id=:p ORDER BY i.name, l.id")
        .param("p", id).query((r, n) -> new PoLineView(r.getObject(1, UUID.class), r.getObject(2, UUID.class), r.getString(3), r.getString(4), r.getBigDecimal(5), r.getBigDecimal(6), r.getBigDecimal(7), r.getBigDecimal(8))).list();
    return Optional.of(new PoView((UUID) h[0], (UUID) h[1], (String) h[2], (UUID) h[3], (String) h[4], (String) h[5], (LocalDate) h[6], (String) h[7], (BigDecimal) h[8], (Instant) h[9], (Instant) h[10], (String) h[11], lines));
  }
  @Override public List<PoSummary> pos(UUID t, UUID o, String status, int limit) {
    return db.sql("SELECT p.id, p.po_number, v.name, p.status, p.expected_date, p.total_estimate, p.created_at, (SELECT count(*) FROM purchase_order_lines l WHERE l.po_id=p.id) FROM purchase_orders p JOIN vendors v ON v.id=p.vendor_id WHERE p.tenant_id=:t AND p.outlet_id=:o AND (:s::text IS NULL OR p.status=:s) ORDER BY p.created_at DESC LIMIT :l")
        .param("t", t).param("o", o).param("s", status, java.sql.Types.VARCHAR).param("l", limit)
        .query((r, n) -> new PoSummary(r.getObject(1, UUID.class), r.getString(2), r.getString(3), r.getString(4), d(r, "expected_date"), r.getBigDecimal(6), ts(r, "created_at"), r.getInt(8))).list();
  }
  @Override public void setPoStatus(UUID id, String status, boolean sent, String reason) {
    db.sql("UPDATE purchase_orders SET status=:s, sent_at = CASE WHEN :sent THEN now() ELSE sent_at END, cancelled_reason = coalesce(:r, cancelled_reason), version=version+1 WHERE id=:id").param("s", status).param("sent", sent).param("r", reason, java.sql.Types.VARCHAR).param("id", id).update();
  }
  @Override public void addReceived(UUID poLine, BigDecimal delta) {
    db.sql("UPDATE purchase_order_lines SET received_qty = greatest(0, received_qty + :d) WHERE id=:id").param("d", delta).param("id", poLine).update();
  }

  // ---- goods receipts
  @Override public void insertGrn(UUID id, UUID t, UUID o, UUID v, UUID po, String number, String inv, LocalDate invDate, LocalDate due, BigDecimal sub, BigDecimal tax, BigDecimal other, BigDecimal round, BigDecimal total, String notes, UUID by) {
    db.sql("INSERT INTO goods_receipts(id,tenant_id,outlet_id,vendor_id,po_id,grn_number,status,invoice_number,invoice_date,due_date,subtotal,tax_total,other_charges,round_off,total_amount,notes,created_by) VALUES (:id,:t,:o,:v,:po,:n,'DRAFT',:inv,:idt,:due,:sub,:tax,:oth,:rnd,:tot,:no,:by)")
        .param("id", id).param("t", t).param("o", o).param("v", v).param("po", po, java.sql.Types.OTHER).param("n", number).param("inv", inv, java.sql.Types.VARCHAR).param("idt", invDate, java.sql.Types.DATE).param("due", due, java.sql.Types.DATE)
        .param("sub", sub).param("tax", tax).param("oth", other).param("rnd", round).param("tot", total).param("no", notes, java.sql.Types.VARCHAR).param("by", by).update();
  }
  @Override public void insertGrnLine(UUID grn, UUID poLine, UUID item, BigDecimal qty, String unit, BigDecimal toBase, BigDecimal qtyBase, BigDecimal price, BigDecimal costBase, BigDecimal amount) {
    db.sql("INSERT INTO goods_receipt_lines(grn_id,po_line_id,stock_item_id,qty_purchase,purchase_unit_code,purchase_to_base,qty_base,unit_price,unit_cost_base,line_amount) VALUES (:g,:pl,:i,:q,:u,:tb,:qb,:p,:c,:a)")
        .param("g", grn).param("pl", poLine, java.sql.Types.OTHER).param("i", item).param("q", qty).param("u", unit).param("tb", toBase).param("qb", qtyBase).param("p", price).param("c", costBase).param("a", amount).update();
  }
  @Override public void updateGrnHeader(UUID id, UUID v, UUID po, String inv, LocalDate invDate, LocalDate due, BigDecimal sub, BigDecimal tax, BigDecimal other, BigDecimal round, BigDecimal total, String notes) {
    db.sql("UPDATE goods_receipts SET vendor_id=:v, po_id=:po, invoice_number=:inv, invoice_date=:idt, due_date=:due, subtotal=:sub, tax_total=:tax, other_charges=:oth, round_off=:rnd, total_amount=:tot, notes=:no, version=version+1 WHERE id=:id")
        .param("v", v).param("po", po, java.sql.Types.OTHER).param("inv", inv, java.sql.Types.VARCHAR).param("idt", invDate, java.sql.Types.DATE).param("due", due, java.sql.Types.DATE).param("sub", sub).param("tax", tax).param("oth", other).param("rnd", round).param("tot", total).param("no", notes, java.sql.Types.VARCHAR).param("id", id).update();
  }
  @Override public void deleteGrnLines(UUID grn) { db.sql("DELETE FROM goods_receipt_lines WHERE grn_id=:g").param("g", grn).update(); }
  @Override public void deleteGrn(UUID id) { db.sql("DELETE FROM goods_receipts WHERE id=:id").param("id", id).update(); }
  private static final String PAID = "coalesce((SELECT sum(a.amount) FROM vendor_payment_allocations a JOIN vendor_payments p ON p.id=a.payment_id WHERE a.grn_id=g.id AND p.voided_at IS NULL),0)";
  @Override public Optional<GrnView> grn(UUID tenant, UUID id, boolean lock) {
    var head = db.sql("SELECT g.id, g.outlet_id, g.grn_number, g.vendor_id, v.name, g.po_id, po.po_number, g.status, g.invoice_number, g.invoice_date, g.due_date, g.subtotal, g.tax_total, g.other_charges, g.round_off, g.total_amount, " + PAID + " AS paid, g.notes, g.posted_at, g.void_reason FROM goods_receipts g JOIN vendors v ON v.id=g.vendor_id LEFT JOIN purchase_orders po ON po.id=g.po_id WHERE g.id=:id AND g.tenant_id=:t" + (lock ? " FOR UPDATE OF g" : ""))
        .param("id", id).param("t", tenant).query((r, n) -> new Object[] {r.getObject(1, UUID.class), r.getObject(2, UUID.class), r.getString(3), r.getObject(4, UUID.class), r.getString(5), r.getObject(6, UUID.class), r.getString(7), r.getString(8), r.getString(9), d(r, "invoice_date"), d(r, "due_date"),
            r.getBigDecimal(12), r.getBigDecimal(13), r.getBigDecimal(14), r.getBigDecimal(15), r.getBigDecimal(16), r.getBigDecimal("paid"), r.getString("notes"), ts(r, "posted_at"), r.getString("void_reason")}).optional();
    if (head.isEmpty()) return Optional.empty();
    var h = head.get();
    var lines = db.sql("SELECT l.id, l.stock_item_id, i.name, l.purchase_unit_code, l.qty_purchase, l.unit_price, l.line_amount, l.qty_base, l.unit_cost_base, l.price_change_percent, coalesce(l.price_alert,false) FROM goods_receipt_lines l JOIN stock_items i ON i.id=l.stock_item_id WHERE l.grn_id=:g ORDER BY i.name, l.id")
        .param("g", id).query((r, n) -> new GrnLineView(r.getObject(1, UUID.class), r.getObject(2, UUID.class), r.getString(3), r.getString(4), r.getBigDecimal(5), r.getBigDecimal(6), r.getBigDecimal(7), r.getBigDecimal(8), r.getBigDecimal(9), r.getBigDecimal(10), r.getBoolean(11))).list();
    return Optional.of(new GrnView((UUID) h[0], (UUID) h[1], (String) h[2], (UUID) h[3], (String) h[4], (UUID) h[5], (String) h[6], (String) h[7], (String) h[8], (LocalDate) h[9], (LocalDate) h[10], (BigDecimal) h[11], (BigDecimal) h[12], (BigDecimal) h[13], (BigDecimal) h[14], (BigDecimal) h[15], (BigDecimal) h[16], (String) h[17], (Instant) h[18], (String) h[19], lines));
  }
  @Override public List<GrnSummary> grns(UUID t, UUID o, String status, int limit) {
    return db.sql("SELECT g.id, g.grn_number, v.name, g.status, g.invoice_number, g.invoice_date, g.total_amount, " + PAID + ", g.received_at FROM goods_receipts g JOIN vendors v ON v.id=g.vendor_id WHERE g.tenant_id=:t AND g.outlet_id=:o AND (:s::text IS NULL OR g.status=:s) ORDER BY g.received_at DESC, g.id LIMIT :l")
        .param("t", t).param("o", o).param("s", status, java.sql.Types.VARCHAR).param("l", limit)
        .query((r, n) -> new GrnSummary(r.getObject(1, UUID.class), r.getString(2), r.getString(3), r.getString(4), r.getString(5), d(r, "invoice_date"), r.getBigDecimal(7), r.getBigDecimal(8), ts(r, "received_at"))).list();
  }
  @Override public void setLinePrice(UUID line, BigDecimal pct, boolean alert) { db.sql("UPDATE goods_receipt_lines SET price_change_percent=:p, price_alert=:a WHERE id=:id").param("p", pct, java.sql.Types.NUMERIC).param("a", alert).param("id", line).update(); }
  @Override public void markPosted(UUID id, UUID by, Instant at) { db.sql("UPDATE goods_receipts SET status='POSTED', posted_by=:b, posted_at=:a, version=version+1 WHERE id=:id").param("b", by).param("a", t(at)).param("id", id).update(); }
  @Override public void markVoid(UUID id, String reason) { db.sql("UPDATE goods_receipts SET status='VOID', voided_by=NULL, void_reason=:r, version=version+1 WHERE id=:id").param("r", reason).param("id", id).update(); }
  @Override public boolean invoiceTaken(UUID t, UUID v, String inv, UUID except) {
    return db.sql("SELECT EXISTS (SELECT 1 FROM goods_receipts WHERE tenant_id=:t AND vendor_id=:v AND status<>'VOID' AND lower(regexp_replace(invoice_number,'\\s+','','g')) = lower(regexp_replace(:i,'\\s+','','g')) AND (:x::uuid IS NULL OR id<>:x))")
        .param("t", t).param("v", v).param("i", inv).param("x", except, java.sql.Types.OTHER).query(Boolean.class).single();
  }
  @Override public boolean hasPayments(UUID grn) {
    return db.sql("SELECT EXISTS (SELECT 1 FROM vendor_payment_allocations a JOIN vendor_payments p ON p.id=a.payment_id WHERE a.grn_id=:g AND p.voided_at IS NULL)").param("g", grn).query(Boolean.class).single();
  }

  // ---- vendor payments
  @Override public void insertPayment(UUID id, UUID t, UUID v, UUID o, LocalDate on, BigDecimal amt, String method, String ref, UUID by) {
    db.sql("INSERT INTO vendor_payments(id,tenant_id,vendor_id,outlet_id,paid_on,amount,method,reference,recorded_by) VALUES (:id,:t,:v,:o,:on,:a,:m,:r,:by)")
        .param("id", id).param("t", t).param("v", v).param("o", o, java.sql.Types.OTHER).param("on", on).param("a", amt).param("m", method).param("r", ref, java.sql.Types.VARCHAR).param("by", by).update();
  }
  @Override public void insertAllocation(UUID p, UUID g, BigDecimal a) { db.sql("INSERT INTO vendor_payment_allocations(payment_id,grn_id,amount) VALUES (:p,:g,:a)").param("p", p).param("g", g).param("a", a).update(); }
  private static final String PAY = "SELECT p.id, p.vendor_id, v.name, p.paid_on, p.amount, coalesce((SELECT sum(a.amount) FROM vendor_payment_allocations a WHERE a.payment_id=p.id),0), p.method, p.reference, p.voided_at FROM vendor_payments p JOIN vendors v ON v.id=p.vendor_id WHERE p.tenant_id=:t";
  private static VendorPaymentView pay(java.sql.ResultSet r, int n) throws java.sql.SQLException { return new VendorPaymentView(r.getObject(1, UUID.class), r.getObject(2, UUID.class), r.getString(3), d(r, "paid_on"), r.getBigDecimal(5), r.getBigDecimal(6), r.getString(7), r.getString(8), ts(r, "voided_at")); }
  @Override public Optional<VendorPaymentView> payment(UUID t, UUID id) { return db.sql(PAY + " AND p.id=:id").param("t", t).param("id", id).query(JdbcPurchasingRepository::pay).optional(); }
  @Override public void voidPayment(UUID id, Instant at) { db.sql("UPDATE vendor_payments SET voided_at=:a WHERE id=:id AND voided_at IS NULL").param("a", t(at)).param("id", id).update(); }
  @Override public List<VendorPaymentView> payments(UUID t, UUID v, int limit) {
    return db.sql(PAY + " AND (:v::uuid IS NULL OR p.vendor_id=:v) ORDER BY p.paid_on DESC, p.created_at DESC LIMIT :l").param("t", t).param("v", v, java.sql.Types.OTHER).param("l", limit).query(JdbcPurchasingRepository::pay).list();
  }
  @Override public List<PayableRow> openInvoices(UUID t, UUID v, UUID o, LocalDate asOf) {
    return db.sql("SELECT * FROM (SELECT g.id, g.grn_number, g.vendor_id, vd.name, g.invoice_number, g.invoice_date, g.due_date, g.total_amount AS total, " + PAID + " AS paid FROM goods_receipts g JOIN vendors vd ON vd.id=g.vendor_id WHERE g.tenant_id=:t AND g.status='POSTED' AND (:v::uuid IS NULL OR g.vendor_id=:v) AND (:o::uuid IS NULL OR g.outlet_id=:o)) x WHERE total - paid > 0 ORDER BY coalesce(due_date, invoice_date), grn_number LIMIT 1000")
        .param("t", t).param("v", v, java.sql.Types.OTHER).param("o", o, java.sql.Types.OTHER)
        .query((r, n) -> { var due = d(r, "due_date"); var base = due != null ? due : d(r, "invoice_date"); var bal = r.getBigDecimal("total").subtract(r.getBigDecimal("paid"));
          return new PayableRow(r.getObject(1, UUID.class), r.getString(2), r.getObject(3, UUID.class), r.getString(4), r.getString(5), d(r, "invoice_date"), due, r.getBigDecimal("total"), r.getBigDecimal("paid"), bal, base == null ? 0 : (int) Math.max(0, java.time.temporal.ChronoUnit.DAYS.between(base, asOf))); }).list();
  }
  @Override public Map<UUID, BigDecimal> credits(UUID t, UUID v) {
    var m = new HashMap<UUID, BigDecimal>();
    db.sql("SELECT vendor_id, sum(credit_amount) FROM purchase_returns WHERE tenant_id=:t AND status='POSTED' AND (:v::uuid IS NULL OR vendor_id=:v) GROUP BY vendor_id").param("t", t).param("v", v, java.sql.Types.OTHER).query((r, n) -> m.put(r.getObject(1, UUID.class), r.getBigDecimal(2))).list();
    return m;
  }

  // ---- returns
  @Override public void insertReturn(UUID id, UUID t, UUID o, UUID v, UUID grn, String number, String reason, BigDecimal credit, UUID by, Instant at) {
    db.sql("INSERT INTO purchase_returns(id,tenant_id,outlet_id,vendor_id,grn_id,return_number,status,reason,credit_amount,created_by,posted_by,posted_at) VALUES (:id,:t,:o,:v,:g,:n,'POSTED',:r,:c,:by,:by,:a)")
        .param("id", id).param("t", t).param("o", o).param("v", v).param("g", grn, java.sql.Types.OTHER).param("n", number).param("r", reason).param("c", credit).param("by", by).param("a", t(at)).update();
  }
  @Override public void insertReturnLine(UUID ret, UUID item, BigDecimal q) { db.sql("INSERT INTO purchase_return_lines(return_id,stock_item_id,qty_base) VALUES (:r,:i,:q)").param("r", ret).param("i", item).param("q", q).update(); }
  @Override public List<ReturnView> returns(UUID t, UUID o, int limit) {
    return db.sql("SELECT r.id, r.return_number, v.name, r.reason, r.credit_amount, r.posted_at FROM purchase_returns r JOIN vendors v ON v.id=r.vendor_id WHERE r.tenant_id=:t AND r.outlet_id=:o ORDER BY r.created_at DESC LIMIT :l")
        .param("t", t).param("o", o).param("l", limit).query((r, n) -> new ReturnView(r.getObject(1, UUID.class), r.getString(2), r.getString(3), r.getString(4), r.getBigDecimal(5), ts(r, "posted_at"))).list();
  }
}
