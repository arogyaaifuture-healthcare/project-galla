package app.galla.creditnotes;

import app.galla.creditnotes.CreditNoteDtos.*;
import app.galla.common.Money;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcCreditNoteRepository implements CreditNoteRepository {
  private final JdbcClient db;
  JdbcCreditNoteRepository(JdbcClient db) { this.db = db; }
  private static String m(BigDecimal v) { return v == null ? "0.00" : Money.round(v).toPlainString(); }
  private static String q(BigDecimal v) { return v == null ? "0" : v.stripTrailingZeros().toPlainString(); }

  private static final String BILL = """
      SELECT b.id, b.outlet_id, b.status, b.grand_total, b.total_before_round_off, b.bill_number, b.generated_at, o.timezone, o.day_start_hour, o.fiscal_year_start_month, o.round_off_mode
      FROM bills b JOIN outlets o ON o.id = b.outlet_id WHERE b.id = :id AND b.tenant_id = :t""";
  private static final RowMapper<BillCtx> BILL_MAP = (r, i) -> new BillCtx(r.getObject("id", UUID.class), r.getObject("outlet_id", UUID.class), r.getString("status"), r.getBigDecimal("grand_total"), r.getBigDecimal("total_before_round_off"),
      r.getString("bill_number"), r.getTimestamp("generated_at").toInstant(), r.getString("timezone"), r.getInt("day_start_hour"), r.getInt("fiscal_year_start_month"), r.getString("round_off_mode"));
  @Override public Optional<BillCtx> lockBill(UUID t, UUID id) { return db.sql(BILL + " FOR UPDATE OF b").param("id", id).param("t", t).query(BILL_MAP).optional(); }
  @Override public Optional<BillCtx> bill(UUID t, UUID id) { return db.sql(BILL).param("id", id).param("t", t).query(BILL_MAP).optional(); }

  @Override public List<Line> lines(UUID t, UUID bill) {
    record Raw(UUID id, int no, String type, String name, BigDecimal qty, BigDecimal unit, BigDecimal gross, BigDecimal taxable, BigDecimal tax, BigDecimal total, BigDecimal rq, BigDecimal rg, BigDecimal rtx, BigDecimal rt, BigDecimal rlt) {}
    var raws = db.sql("""
        SELECT l.id, l.line_no, l.line_type, l.name, l.quantity, l.unit_price, l.line_gross, l.taxable_amount, l.tax_amount, l.line_total,
               coalesce(r.q,0) AS rq, coalesce(r.g,0) AS rg, coalesce(r.tx,0) AS rtx, coalesce(r.t,0) AS rt, coalesce(r.lt,0) AS rlt
        FROM bill_lines l LEFT JOIN (SELECT bill_line_id, sum(quantity) q, sum(line_gross) g, sum(taxable_amount) tx, sum(tax_amount) t, sum(line_total) lt FROM credit_note_lines WHERE tenant_id = :t GROUP BY bill_line_id) r ON r.bill_line_id = l.id
        WHERE l.bill_id = :b AND l.tenant_id = :t AND l.active ORDER BY l.line_no""").param("t", t).param("b", bill)
        .query((r, i) -> new Raw(r.getObject("id", UUID.class), r.getInt("line_no"), r.getString("line_type"), r.getString("name"), r.getBigDecimal("quantity"), r.getBigDecimal("unit_price"), r.getBigDecimal("line_gross"),
            r.getBigDecimal("taxable_amount"), r.getBigDecimal("tax_amount"), r.getBigDecimal("line_total"), r.getBigDecimal("rq"), r.getBigDecimal("rg"), r.getBigDecimal("rtx"), r.getBigDecimal("rt"), r.getBigDecimal("rlt"))).list();
    Map<UUID, List<Comp>> comps = new HashMap<>();
    db.sql("SELECT x.bill_line_id, x.component_name, x.rate_percent, x.taxable_amount, x.tax_amount FROM bill_line_taxes x JOIN bill_lines l ON l.id = x.bill_line_id WHERE l.bill_id = :b AND l.tenant_id = :t ORDER BY x.bill_line_id, x.component_name, x.rate_percent")
        .param("b", bill).param("t", t).query((r, i) -> { comps.computeIfAbsent(r.getObject("bill_line_id", UUID.class), k -> new ArrayList<>()).add(new Comp(r.getString("component_name"), r.getBigDecimal("rate_percent"), r.getBigDecimal("taxable_amount"), r.getBigDecimal("tax_amount"))); return 0; }).list();
    Map<String, BigDecimal> doneComp = new HashMap<>();
    db.sql("""
        SELECT cl.bill_line_id, x.component_name, x.rate_percent, sum(x.tax_amount) AS tax FROM credit_note_line_taxes x JOIN credit_note_lines cl ON cl.id = x.credit_note_line_id
        WHERE cl.tenant_id = :t AND cl.bill_line_id IN (SELECT id FROM bill_lines WHERE bill_id = :b) GROUP BY cl.bill_line_id, x.component_name, x.rate_percent""").param("b", bill).param("t", t)
        .query((r, i) -> { doneComp.put(r.getObject("bill_line_id", UUID.class) + "|" + r.getString("component_name") + "|" + r.getBigDecimal("rate_percent").toPlainString(), r.getBigDecimal("tax")); return 0; }).list();
    var out = new ArrayList<Line>();
    for (var x : raws) {
      var cs = comps.getOrDefault(x.id(), List.of());
      var ct = cs.stream().map(c -> doneComp.getOrDefault(x.id() + "|" + c.name() + "|" + c.rate().toPlainString(), Money.ZERO)).toList();
      out.add(new Line(x.id(), x.no(), x.type(), x.name(), x.qty(), x.unit(), x.gross(), x.taxable(), x.tax(), x.total(), cs, new Done(x.rq(), x.rg(), x.rtx(), x.rt(), x.rlt(), ct)));
    }
    return out;
  }
  @Override public BigDecimal refundedGrand(UUID t, UUID b) { return db.sql("SELECT coalesce(sum(grand_total),0) FROM credit_notes WHERE bill_id=:b AND tenant_id=:t").param("b", b).param("t", t).query(BigDecimal.class).single(); }
  @Override public BigDecimal refundedBeforeRound(UUID t, UUID b) { return db.sql("SELECT coalesce(sum(total_before_round_off),0) FROM credit_notes WHERE bill_id=:b AND tenant_id=:t").param("b", b).param("t", t).query(BigDecimal.class).single(); }
  @Override public List<String> paidMethods(UUID t, UUID b) { return db.sql("SELECT DISTINCT method FROM payments WHERE bill_id=:b AND tenant_id=:t AND status='SUCCESS' ORDER BY method").param("b", b).param("t", t).query(String.class).list(); }
  @Override public int nextSeq(UUID outlet, String fy) {
    return db.sql("INSERT INTO bill_counters(outlet_id,series,fiscal_year,last_no) VALUES (:o,'CN',:f,1) ON CONFLICT (outlet_id,series,fiscal_year) DO UPDATE SET last_no=bill_counters.last_no+1 RETURNING last_no")
        .param("o", outlet).param("f", fy).query(Integer.class).single();
  }
  @Override public UUID insertNote(UUID t, NewNote n) {
    return db.sql("""
        INSERT INTO credit_notes(id,tenant_id,outlet_id,bill_id,series,fiscal_year,cn_seq,cn_number,business_date,reason_code,reason,refund_method,refund_reference,shift_id,taxable_total,tax_total,total_before_round_off,round_off,grand_total,approved_by,created_by)
        VALUES (gen_random_uuid(),:t,:o,:b,'CN',:fy,:seq,:no,:d,:rc,:r,:m,:ref,CAST(:sh AS uuid),:tx,:tax,:br,:ro,:g,:ap,:cb) RETURNING id""")
        .param("t", t).param("o", n.outletId()).param("b", n.billId()).param("fy", n.fiscalYear()).param("seq", n.seq()).param("no", n.number()).param("d", n.businessDate()).param("rc", n.reasonCode()).param("r", n.reason())
        .param("m", n.method()).param("ref", n.reference()).param("sh", n.shiftId()).param("tx", n.taxable()).param("tax", n.tax()).param("br", n.beforeRound()).param("ro", n.roundOff()).param("g", n.grand())
        .param("ap", n.approvedBy()).param("cb", n.createdBy()).query(UUID.class).single();
  }
  @Override public void insertLine(UUID t, UUID note, NewLine l) {
    var id = db.sql("INSERT INTO credit_note_lines(id,tenant_id,credit_note_id,bill_line_id,quantity,line_gross,discount_amount,taxable_amount,tax_amount,line_total,restock) VALUES (gen_random_uuid(),:t,:n,:bl,:q,:g,:d,:tx,:tax,:lt,:rs) RETURNING id")
        .param("t", t).param("n", note).param("bl", l.billLineId()).param("q", l.qty()).param("g", l.gross()).param("d", l.discount()).param("tx", l.taxable()).param("tax", l.tax()).param("lt", l.total()).param("rs", l.restock()).query(UUID.class).single();
    for (var c : l.comps()) db.sql("INSERT INTO credit_note_line_taxes(id,credit_note_line_id,component_name,rate_percent,taxable_amount,tax_amount) VALUES (gen_random_uuid(),:l,:n,:r,:tx,:tax)")
        .param("l", id).param("n", c.name()).param("r", c.rate()).param("tx", c.taxable()).param("tax", c.tax()).update();
  }
  @Override public void releaseCoupon(UUID t, UUID bill) {
    db.sql("UPDATE coupon_redemptions SET status='RELEASED', released_at=now(), release_reason='FULL_REFUND' WHERE bill_id=:b AND tenant_id=:t AND status='ACTIVE'").param("b", bill).param("t", t).update();
  }

  private static final String NOTE = """
      SELECT c.id, c.cn_number, c.bill_id, b.bill_number, c.business_date, c.reason_code, c.reason, c.refund_method, c.refund_reference, c.taxable_total, c.tax_total, c.round_off, c.grand_total, c.created_at,
             (SELECT u.full_name FROM users u WHERE u.id = c.approved_by) AS approver, (SELECT u.full_name FROM users u WHERE u.id = c.created_by) AS creator
      FROM credit_notes c JOIN bills b ON b.id = c.bill_id WHERE c.tenant_id = :t""";
  private CreditNoteView fill(java.sql.ResultSet r) throws java.sql.SQLException {
    var id = r.getObject("id", UUID.class);
    var lines = db.sql("SELECT cl.bill_line_id, bl.name, cl.quantity, cl.line_gross, cl.taxable_amount, cl.tax_amount, cl.line_total, cl.restock FROM credit_note_lines cl JOIN bill_lines bl ON bl.id = cl.bill_line_id WHERE cl.credit_note_id = :c ORDER BY bl.line_no")
        .param("c", id).query((x, i) -> new NoteLine(x.getObject("bill_line_id", UUID.class), x.getString("name"), q(x.getBigDecimal("quantity")), m(x.getBigDecimal("line_gross")), m(x.getBigDecimal("taxable_amount")), m(x.getBigDecimal("tax_amount")),
            m(x.getBigDecimal("line_total")), x.getBoolean("restock"))).list();
    var taxes = db.sql("SELECT x.component_name, x.rate_percent, sum(x.taxable_amount) AS tx, sum(x.tax_amount) AS tax FROM credit_note_line_taxes x JOIN credit_note_lines cl ON cl.id = x.credit_note_line_id WHERE cl.credit_note_id = :c GROUP BY x.component_name, x.rate_percent ORDER BY x.component_name, x.rate_percent")
        .param("c", id).query((x, i) -> new NoteTax(x.getString("component_name"), q(x.getBigDecimal("rate_percent")), m(x.getBigDecimal("tx")), m(x.getBigDecimal("tax")))).list();
    return new CreditNoteView(id, r.getString("cn_number"), r.getObject("bill_id", UUID.class), r.getString("bill_number"), r.getObject("business_date", java.time.LocalDate.class), r.getString("reason_code"), r.getString("reason"), r.getString("refund_method"),
        r.getString("refund_reference"), m(r.getBigDecimal("taxable_total")), m(r.getBigDecimal("tax_total")), m(r.getBigDecimal("round_off")), m(r.getBigDecimal("grand_total")), r.getString("approver"), r.getString("creator"), r.getTimestamp("created_at").toInstant(), lines, taxes);
  }
  @Override public List<CreditNoteView> forBill(UUID t, UUID bill) { return db.sql(NOTE + " AND c.bill_id = :b ORDER BY c.cn_seq").param("t", t).param("b", bill).query((r, i) -> fill(r)).list(); }
  @Override public Optional<CreditNoteView> get(UUID t, UUID id) { return db.sql(NOTE + " AND c.id = :id").param("t", t).param("id", id).query((r, i) -> fill(r)).optional(); }
}
