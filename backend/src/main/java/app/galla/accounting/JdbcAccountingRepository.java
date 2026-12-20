package app.galla.accounting;

import app.galla.accounting.AccountingDtos.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcAccountingRepository implements AccountingRepository {
  private final JdbcClient db; private final ObjectMapper om;
  JdbcAccountingRepository(JdbcClient db, ObjectMapper om) { this.db = db; this.om = om; }

  /** The outlet's business date of a moment: the clock shifted back by the hour the day starts at. */
  private static String bd(String column) { return "((" + column + " AT TIME ZONE o.timezone) - make_interval(hours => o.day_start_hour))::date"; }
  /** A loose time window so the index on (outlet, time) can be used; the exact business-date test follows. */
  private static Timestamp lo(LocalDate d) { return Timestamp.from(d.minusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC)); }
  private static Timestamp hi(LocalDate d) { return Timestamp.from(d.plusDays(2).atStartOfDay().toInstant(ZoneOffset.UTC)); }
  private static String m(BigDecimal v) { return (v == null ? BigDecimal.ZERO : v).setScale(2, RoundingMode.HALF_UP).toPlainString(); }
  private static String q(BigDecimal v) { return v == null ? "0" : v.stripTrailingZeros().toPlainString(); }
  private static BigDecimal n(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }
  private static String s(String v) { return v == null ? "" : v; }
  private JdbcClient.StatementSpec win(String sql, UUID t, UUID o, LocalDate f, LocalDate to) {
    return db.sql(sql).param("t", t).param("o", o).param("f", f).param("to", to).param("lo", lo(f)).param("hi", hi(to));
  }
  private static final String BILL_WHERE = " b.tenant_id=:t AND b.outlet_id=:o AND b.generated_at >= :lo AND b.generated_at < :hi AND " + bd("b.generated_at") + " BETWEEN :f AND :to ";
  /** The tax components of one bill line, summed by kind. */
  private static final String LINE_TAX = """
      coalesce((SELECT sum(x.rate_percent) FROM bill_line_taxes x WHERE x.bill_line_id=bl.id),0) AS rate,
      coalesce((SELECT sum(x.tax_amount) FROM bill_line_taxes x WHERE x.bill_line_id=bl.id AND upper(x.component_name)='CGST'),0) AS cgst,
      coalesce((SELECT sum(x.tax_amount) FROM bill_line_taxes x WHERE x.bill_line_id=bl.id AND upper(x.component_name)='SGST'),0) AS sgst,
      coalesce((SELECT sum(x.tax_amount) FROM bill_line_taxes x WHERE x.bill_line_id=bl.id AND upper(x.component_name)='IGST'),0) AS igst,
      coalesce((SELECT sum(x.tax_amount) FROM bill_line_taxes x WHERE x.bill_line_id=bl.id AND upper(x.component_name) NOT IN ('CGST','SGST','IGST')),0) AS other""";

  @Override public Optional<OutletInfo> outlet(UUID t, UUID o) {
    return db.sql("SELECT code, name, coalesce(tax_registration_no,'') AS gstin FROM outlets WHERE tenant_id=:t AND id=:o").param("t", t).param("o", o)
        .query((r, i) -> new OutletInfo(r.getString("code"), r.getString("name"), r.getString("gstin"))).optional();
  }

  @Override public List<RegisterRow> register(UUID t, UUID o, LocalDate f, LocalDate to, int limit) {
    var sql = "SELECT * FROM (SELECT " + bd("b.generated_at") + " AS bd, b.bill_number, b.status, coalesce(b.customer_name,'') AS cust, coalesce(b.buyer_gstin,'') AS gstin, coalesce(l.taxable,0) AS taxable, b.discount_total, b.service_charge_total,"
        + " coalesce(x.cgst,0) AS cgst, coalesce(x.sgst,0) AS sgst, coalesce(x.igst,0) AS igst, coalesce(x.other,0) AS other, b.tax_total, b.round_off, b.grand_total, coalesce(p.methods,'') AS methods, b.generated_at"
        + " FROM bills b JOIN outlets o ON o.id=b.outlet_id"
        + " LEFT JOIN LATERAL (SELECT sum(bl.taxable_amount) AS taxable FROM bill_lines bl WHERE bl.bill_id=b.id AND bl.line_type IN ('ITEM','SERVICE_CHARGE')) l ON true"
        + " LEFT JOIN LATERAL (SELECT sum(CASE WHEN upper(y.component_name)='CGST' THEN y.tax_amount END) AS cgst, sum(CASE WHEN upper(y.component_name)='SGST' THEN y.tax_amount END) AS sgst,"
        + "   sum(CASE WHEN upper(y.component_name)='IGST' THEN y.tax_amount END) AS igst, sum(CASE WHEN upper(y.component_name) NOT IN ('CGST','SGST','IGST') THEN y.tax_amount END) AS other"
        + "   FROM bill_line_taxes y JOIN bill_lines bl ON bl.id=y.bill_line_id WHERE bl.bill_id=b.id) x ON true"
        + " LEFT JOIN LATERAL (SELECT string_agg(DISTINCT pm.method, '+' ORDER BY pm.method) AS methods FROM payments pm WHERE pm.bill_id=b.id AND pm.status='SUCCESS') p ON true"
        + " WHERE" + BILL_WHERE + ") z ORDER BY z.bd, z.generated_at, z.bill_number LIMIT :lim";
    return win(sql, t, o, f, to).param("lim", limit + 1).query((r, i) -> new RegisterRow(r.getDate("bd").toString(), r.getString("bill_number"), r.getString("status"), r.getString("cust"), r.getString("gstin"), m(r.getBigDecimal("taxable")),
        m(r.getBigDecimal("discount_total")), m(r.getBigDecimal("service_charge_total")), m(r.getBigDecimal("cgst")), m(r.getBigDecimal("sgst")), m(r.getBigDecimal("igst")), m(r.getBigDecimal("other")),
        m(r.getBigDecimal("tax_total")), m(r.getBigDecimal("round_off")), m(r.getBigDecimal("grand_total")), r.getString("methods"))).list();
  }

  @Override public List<RateRow> b2cByRate(UUID t, UUID o, LocalDate f, LocalDate to) {
    var sql = "SELECT s.rate, sum(s.taxable) AS taxable, sum(s.cgst) AS cgst, sum(s.sgst) AS sgst, sum(s.igst) AS igst, sum(s.other) AS other, sum(s.tax) AS tax FROM ("
        + " SELECT bl.taxable_amount AS taxable, bl.tax_amount AS tax, " + LINE_TAX
        + " FROM bills b JOIN outlets o ON o.id=b.outlet_id JOIN bill_lines bl ON bl.bill_id=b.id AND bl.active AND bl.line_type IN ('ITEM','SERVICE_CHARGE')"
        + " WHERE b.status <> 'VOID' AND b.buyer_gstin IS NULL AND" + BILL_WHERE + ") s GROUP BY s.rate ORDER BY s.rate";
    return win(sql, t, o, f, to).query((r, i) -> new RateRow(q(r.getBigDecimal("rate")), m(r.getBigDecimal("taxable")), m(r.getBigDecimal("cgst")), m(r.getBigDecimal("sgst")), m(r.getBigDecimal("igst")), m(r.getBigDecimal("other")), m(r.getBigDecimal("tax")))).list();
  }

  @Override public List<B2bRow> b2b(UUID t, UUID o, LocalDate f, LocalDate to) {
    var sql = "SELECT " + bd("b.generated_at") + " AS bd, b.bill_number, b.buyer_gstin, coalesce(b.buyer_legal_name,'') AS buyer, coalesce(b.place_of_supply_state_code,'') AS pos,"
        + " (SELECT coalesce(sum(bl.taxable_amount),0) FROM bill_lines bl WHERE bl.bill_id=b.id AND bl.active) AS taxable, b.tax_total, b.grand_total"
        + " FROM bills b JOIN outlets o ON o.id=b.outlet_id WHERE b.status <> 'VOID' AND b.buyer_gstin IS NOT NULL AND" + BILL_WHERE + " ORDER BY bd, b.bill_number LIMIT 5000";
    return win(sql, t, o, f, to).query((r, i) -> new B2bRow(r.getDate("bd").toString(), r.getString("bill_number"), r.getString("buyer_gstin"), r.getString("buyer"), r.getString("pos"), m(r.getBigDecimal("taxable")), m(r.getBigDecimal("tax_total")), m(r.getBigDecimal("grand_total")))).list();
  }

  @Override public List<HsnRow> hsn(UUID t, UUID o, LocalDate f, LocalDate to) {
    var sql = "SELECT s.hsn, s.rate, sum(s.qty) AS qty, sum(s.taxable) AS taxable, sum(s.tax) AS tax FROM ("
        + " SELECT coalesce(mi.hsn_sac_code,'') AS hsn, bl.quantity AS qty, bl.taxable_amount AS taxable, bl.tax_amount AS tax, coalesce((SELECT sum(x.rate_percent) FROM bill_line_taxes x WHERE x.bill_line_id=bl.id),0) AS rate"
        + " FROM bills b JOIN outlets o ON o.id=b.outlet_id JOIN bill_lines bl ON bl.bill_id=b.id AND bl.active AND bl.line_type IN ('ITEM','SERVICE_CHARGE')"
        + " LEFT JOIN order_items oi ON oi.id=bl.order_item_id LEFT JOIN menu_items mi ON mi.id=oi.menu_item_id"
        + " WHERE b.status <> 'VOID' AND" + BILL_WHERE + ") s GROUP BY s.hsn, s.rate ORDER BY s.hsn, s.rate";
    return win(sql, t, o, f, to).query((r, i) -> new HsnRow(r.getString("hsn"), q(r.getBigDecimal("rate")), q(r.getBigDecimal("qty")), m(r.getBigDecimal("taxable")), m(r.getBigDecimal("tax")))).list();
  }

  private static final String CN_WHERE = " c.tenant_id=:t AND c.outlet_id=:o AND c.business_date BETWEEN :f AND :to ";
  @Override public CreditNoteTotals creditNoteTotals(UUID t, UUID o, LocalDate f, LocalDate to) {
    return win("SELECT count(*) AS n, coalesce(sum(c.taxable_total),0) AS taxable, coalesce(sum(c.tax_total),0) AS tax, coalesce(sum(c.grand_total),0) AS total FROM credit_notes c WHERE" + CN_WHERE, t, o, f, to)
        .query((r, i) -> new CreditNoteTotals(r.getInt("n"), m(r.getBigDecimal("taxable")), m(r.getBigDecimal("tax")), m(r.getBigDecimal("total")))).single();
  }
  @Override public List<CreditNoteRow> creditNotes(UUID t, UUID o, LocalDate f, LocalDate to) {
    return win("SELECT c.business_date, c.cn_number, b.bill_number, c.reason, c.refund_method, c.taxable_total, c.tax_total, c.grand_total FROM credit_notes c JOIN bills b ON b.id=c.bill_id WHERE" + CN_WHERE + " ORDER BY c.business_date, c.cn_number LIMIT 5000", t, o, f, to)
        .query((r, i) -> new CreditNoteRow(r.getDate("business_date").toString(), r.getString("cn_number"), r.getString("bill_number"), s(r.getString("reason")), r.getString("refund_method"), m(r.getBigDecimal("taxable_total")), m(r.getBigDecimal("tax_total")), m(r.getBigDecimal("grand_total")))).list();
  }

  @Override public List<MethodRow> settlement(UUID t, UUID o, LocalDate f, LocalDate to) {
    var pay = "SELECT p.method, count(*) AS n, sum(p.amount) AS amt, sum(p.tip_amount) AS tips FROM payments p JOIN outlets o ON o.id=p.outlet_id WHERE p.tenant_id=:t AND p.outlet_id=:o AND p.status='SUCCESS'"
        + " AND p.created_at >= :lo AND p.created_at < :hi AND " + bd("p.created_at") + " BETWEEN :f AND :to GROUP BY p.method";
    var ref = "SELECT c.refund_method AS method, sum(c.grand_total) AS amt FROM credit_notes c WHERE" + CN_WHERE + "GROUP BY c.refund_method";
    var sql = "SELECT coalesce(a.method, r.method) AS method, coalesce(a.n,0) AS n, coalesce(a.amt,0) AS amt, coalesce(a.tips,0) AS tips, coalesce(r.amt,0) AS refunded FROM (" + pay + ") a FULL JOIN (" + ref + ") r ON r.method = a.method ORDER BY 1";
    return win(sql, t, o, f, to).query((r, i) -> {
      var amt = n(r.getBigDecimal("amt")); var refunded = n(r.getBigDecimal("refunded"));
      return new MethodRow(r.getString("method"), r.getInt("n"), m(amt), m(r.getBigDecimal("tips")), m(refunded), m(amt.subtract(refunded)));
    }).list();
  }

  @Override public List<DayRate> dayRates(UUID t, UUID o, LocalDate f, LocalDate to) {
    var sql = "SELECT s.bd, s.rate, sum(s.taxable) AS taxable, sum(s.cgst) AS cgst, sum(s.sgst) AS sgst, sum(s.igst) AS igst, sum(s.other) AS other FROM ("
        + " SELECT " + bd("b.generated_at") + " AS bd, bl.taxable_amount AS taxable, " + LINE_TAX
        + " FROM bills b JOIN outlets o ON o.id=b.outlet_id JOIN bill_lines bl ON bl.bill_id=b.id AND bl.active AND bl.line_type IN ('ITEM','SERVICE_CHARGE')"
        + " WHERE b.status <> 'VOID' AND" + BILL_WHERE + ") s GROUP BY s.bd, s.rate ORDER BY s.bd, s.rate";
    return win(sql, t, o, f, to).query((r, i) -> new DayRate(r.getDate("bd").toLocalDate(), n(r.getBigDecimal("rate")), n(r.getBigDecimal("taxable")), n(r.getBigDecimal("cgst")), n(r.getBigDecimal("sgst")), n(r.getBigDecimal("igst")), n(r.getBigDecimal("other")))).list();
  }
  @Override public List<DayTender> dayTenders(UUID t, UUID o, LocalDate f, LocalDate to) {
    var sql = "SELECT " + bd("b.generated_at") + " AS bd, p.method, sum(p.amount) AS amt FROM bills b JOIN outlets o ON o.id=b.outlet_id JOIN payments p ON p.bill_id=b.id AND p.status='SUCCESS'"
        + " WHERE b.status <> 'VOID' AND" + BILL_WHERE + " GROUP BY 1, 2 ORDER BY 1, 2";
    return win(sql, t, o, f, to).query((r, i) -> new DayTender(r.getDate("bd").toLocalDate(), r.getString("method"), n(r.getBigDecimal("amt")))).list();
  }
  @Override public List<DayBills> dayBills(UUID t, UUID o, LocalDate f, LocalDate to) {
    var sql = "SELECT " + bd("b.generated_at") + " AS bd, count(*) AS n, sum(b.grand_total) AS total FROM bills b JOIN outlets o ON o.id=b.outlet_id WHERE b.status <> 'VOID' AND" + BILL_WHERE + " GROUP BY 1 ORDER BY 1";
    return win(sql, t, o, f, to).query((r, i) -> new DayBills(r.getDate("bd").toLocalDate(), r.getInt("n"), n(r.getBigDecimal("total")))).list();
  }
  @Override public List<DayReturn> dayReturns(UUID t, UUID o, LocalDate f, LocalDate to) {
    return win("SELECT c.business_date AS bd, c.refund_method AS method, sum(c.taxable_total) AS taxable, sum(c.tax_total) AS tax, sum(c.grand_total) AS total FROM credit_notes c WHERE" + CN_WHERE + "GROUP BY 1, 2 ORDER BY 1, 2", t, o, f, to)
        .query((r, i) -> new DayReturn(r.getDate("bd").toLocalDate(), r.getString("method"), n(r.getBigDecimal("taxable")), n(r.getBigDecimal("tax")), n(r.getBigDecimal("total")))).list();
  }

  @Override public Optional<Map<String, String>> ledgers(UUID t) {
    return db.sql("SELECT ledgers::text FROM accounting_settings WHERE tenant_id=:t").param("t", t).query(String.class).optional().map((js) -> {
      try { return om.readValue(js, new TypeReference<Map<String, String>>() {}); } catch (java.io.IOException e) { return Map.<String, String>of(); }
    });
  }
  @Override public Optional<String> companyName(UUID t) { return db.sql("SELECT company_name FROM accounting_settings WHERE tenant_id=:t").param("t", t).query(String.class).optional(); }
  @Override public void saveSettings(UUID t, UUID user, String company, Map<String, String> ledgers) {
    try {
      db.sql("INSERT INTO accounting_settings(tenant_id,company_name,ledgers,updated_by,updated_at) VALUES (:t,:c,CAST(:l AS jsonb),:u,now()) ON CONFLICT (tenant_id) DO UPDATE SET company_name=:c, ledgers=CAST(:l AS jsonb), updated_by=:u, updated_at=now()")
          .param("t", t).param("c", company).param("l", om.writeValueAsString(ledgers)).param("u", user).update();
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException(e); }
  }
}
