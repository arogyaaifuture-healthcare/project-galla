package app.galla.reporting;
import app.galla.common.Money;
import app.galla.reporting.ReportsDtos.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcReportsRepository implements ReportsRepository {
  private final JdbcClient db;
  JdbcReportsRepository(JdbcClient db) { this.db = db; }
  private static final String BILLS = " FROM bills b JOIN orders o ON o.id = b.order_id WHERE b.tenant_id = :t AND b.outlet_id = :o AND o.business_date BETWEEN :from AND :to ";
  private static String money(BigDecimal v) { return Money.round(v == null ? BigDecimal.ZERO : v).toPlainString(); }
  private static String qty(BigDecimal v) { return v.stripTrailingZeros().toPlainString(); }
  private JdbcClient.StatementSpec range(String sql, UUID t, UUID o, LocalDate from, LocalDate to) {
    return db.sql(sql).param("t", t).param("o", o).param("from", from).param("to", to);
  }

  @Override public List<OutletRef> activeOutlets(UUID t) {
    return db.sql("SELECT id, name, timezone, day_start_hour FROM outlets WHERE tenant_id = :t AND active ORDER BY created_at, name").param("t", t)
        .query((r, i) -> new OutletRef(r.getObject("id", UUID.class), r.getString("name"), new OutletClock(r.getString("timezone"), r.getInt("day_start_hour")))).list();
  }
  @Override public Optional<OutletClock> outletClock(UUID t, UUID o) {
    return db.sql("SELECT timezone, day_start_hour FROM outlets WHERE id = :o AND tenant_id = :t").param("o", o).param("t", t)
        .query((r, i) -> new OutletClock(r.getString("timezone"), r.getInt("day_start_hour"))).optional();
  }

  @Override public Summary summary(UUID t, UUID o, LocalDate from, LocalDate to) {
    return range("SELECT count(DISTINCT o.id) FILTER (WHERE b.status <> 'VOID') AS orders,"
        + " count(*) FILTER (WHERE b.status <> 'VOID') AS bills, count(*) FILTER (WHERE b.status = 'PAID') AS paid, count(*) FILTER (WHERE b.status = 'VOID') AS voided,"
        + " coalesce(sum(b.grand_total) FILTER (WHERE b.status = 'VOID'), 0) AS voided_amount,"
        + " coalesce(sum(b.subtotal) FILTER (WHERE b.status <> 'VOID' AND NOT b.is_complimentary), 0) AS subtotal, coalesce(sum(b.discount_total) FILTER (WHERE b.status <> 'VOID' AND NOT b.is_complimentary), 0) AS discounts,"
        + " coalesce(sum(b.service_charge_total) FILTER (WHERE b.status <> 'VOID'), 0) AS service_charge, coalesce(sum(b.tax_total) FILTER (WHERE b.status <> 'VOID'), 0) AS tax,"
        + " coalesce(sum(b.round_off) FILTER (WHERE b.status <> 'VOID'), 0) AS round_off, coalesce(sum(b.grand_total) FILTER (WHERE b.status <> 'VOID'), 0) AS grand_total,"
        + " coalesce(sum(b.amount_paid) FILTER (WHERE b.status <> 'VOID'), 0) AS amount_paid" + BILLS, t, o, from, to)
        .query((r, i) -> new Summary(r.getInt("orders"), r.getInt("bills"), r.getInt("paid"), r.getInt("voided"), r.getBigDecimal("voided_amount"), r.getBigDecimal("subtotal"),
            r.getBigDecimal("discounts"), r.getBigDecimal("service_charge"), r.getBigDecimal("tax"), r.getBigDecimal("round_off"), r.getBigDecimal("grand_total"), r.getBigDecimal("amount_paid"))).single();
  }

  @Override public Extras extras(UUID t, UUID o, LocalDate from, LocalDate to) {
    var nc = range("SELECT coalesce(b.nc_reason_code, '?') AS reason, count(*) AS n, coalesce(sum(b.subtotal), 0) AS listed, coalesce(sum(b.nc_tax_liability), 0) AS liability" + BILLS
        + "AND b.status <> 'VOID' AND b.is_complimentary GROUP BY b.nc_reason_code ORDER BY sum(b.subtotal) DESC, b.nc_reason_code", t, o, from, to)
        .query((r, i) -> new Object[] {r.getString("reason"), r.getInt("n"), r.getBigDecimal("listed"), r.getBigDecimal("liability")}).list();
    var coupons = range("SELECT b.coupon_code AS code, count(*) AS n, coalesce(sum(b.discount_total), 0) AS off" + BILLS
        + "AND b.status <> 'VOID' AND b.coupon_id IS NOT NULL GROUP BY b.coupon_code ORDER BY sum(b.discount_total) DESC, b.coupon_code", t, o, from, to)
        .query((r, i) -> new Object[] {r.getString("code"), r.getInt("n"), r.getBigDecimal("off")}).list();
    var tips = range("SELECT coalesce(sum(p.tip_amount) FILTER (WHERE p.method = 'CASH'), 0) AS cash, coalesce(sum(p.tip_amount) FILTER (WHERE p.method <> 'CASH'), 0) AS other"
        + " FROM payments p JOIN bills b ON b.id = p.bill_id JOIN orders o ON o.id = b.order_id"
        + " WHERE b.tenant_id = :t AND b.outlet_id = :o AND o.business_date BETWEEN :from AND :to AND p.status = 'SUCCESS' AND b.status <> 'VOID'", t, o, from, to)
        .query((r, i) -> new BigDecimal[] {r.getBigDecimal("cash"), r.getBigDecimal("other")}).single();
    var cn = db.sql("SELECT count(*) AS n, coalesce(sum(grand_total), 0) AS total FROM credit_notes WHERE tenant_id = :t AND outlet_id = :o AND business_date BETWEEN :from AND :to")
        .param("t", t).param("o", o).param("from", from).param("to", to).query((r, i) -> new Object[] {r.getInt("n"), r.getBigDecimal("total")}).single();
    var pack = range("SELECT coalesce(sum(b.packaging_charge_total), 0)" + BILLS + "AND b.status <> 'VOID'", t, o, from, to).query(BigDecimal.class).single();
    var open = range("SELECT i.name_snapshot AS name, sum(i.quantity) AS qty, sum(round(i.unit_price * i.quantity, 2)) AS amount FROM order_items i JOIN orders od ON od.id = i.order_id WHERE i.tenant_id = :t AND od.outlet_id = :o AND od.business_date BETWEEN :from AND :to"
        + " AND i.is_open_item AND i.status = 'ACTIVE' AND od.status <> 'CANCELLED' GROUP BY i.name_snapshot ORDER BY sum(round(i.unit_price * i.quantity, 2)) DESC, i.name_snapshot", t, o, from, to)
        .query((r, i) -> new OpenItemTotal(r.getString("name"), r.getBigDecimal("qty").stripTrailingZeros().toPlainString(), money(r.getBigDecimal("amount")))).list();
    var credit = db.sql("SELECT coalesce(sum(amount) FILTER (WHERE entry_type = 'CHARGE' AND business_date BETWEEN :from AND :to), 0) AS charged, coalesce(-sum(amount) FILTER (WHERE entry_type = 'PAYMENT' AND business_date BETWEEN :from AND :to), 0) AS settled, "
        + "coalesce(sum(amount) FILTER (WHERE business_date <= :to), 0) AS outstanding FROM customer_ledger WHERE tenant_id = :t AND outlet_id = :o").param("t", t).param("o", o).param("from", from).param("to", to)
        .query((r, i) -> new BigDecimal[] {r.getBigDecimal("charged"), r.getBigDecimal("settled"), r.getBigDecimal("outstanding")}).single();
    BigDecimal openValue = BigDecimal.ZERO; int openLines = 0;
    for (var x : open) { openValue = openValue.add(new BigDecimal(x.amount())); openLines++; }
    int ncBills = 0; BigDecimal ncListed = BigDecimal.ZERO, ncLiability = BigDecimal.ZERO; var byReason = new java.util.ArrayList<ReasonTotal>();
    for (var x : nc) { ncBills += (Integer) x[1]; ncListed = ncListed.add((BigDecimal) x[2]); ncLiability = ncLiability.add((BigDecimal) x[3]); byReason.add(new ReasonTotal((String) x[0], (Integer) x[1], money((BigDecimal) x[2]))); }
    int cBills = 0; BigDecimal cOff = BigDecimal.ZERO; var byCode = new java.util.ArrayList<CodeTotal>();
    for (var x : coupons) { cBills += (Integer) x[1]; cOff = cOff.add((BigDecimal) x[2]); byCode.add(new CodeTotal((String) x[0], (Integer) x[1], money((BigDecimal) x[2]))); }
    return new Extras(ncBills, money(ncListed), money(ncLiability), byReason, cBills, money(cOff), byCode, money(tips[0].add(tips[1])), money(tips[0]), money(tips[1]), (Integer) cn[0], money((BigDecimal) cn[1]), money(pack), openLines, money(openValue), open, money(credit[0]), money(credit[1]), money(credit[2]));
  }

  @Override public int cancelledOrders(UUID t, UUID o, LocalDate from, LocalDate to) {
    return range("SELECT count(*) FROM orders o WHERE o.tenant_id = :t AND o.outlet_id = :o AND o.business_date BETWEEN :from AND :to AND o.status = 'CANCELLED'", t, o, from, to)
        .query(Integer.class).single();
  }

  @Override public List<OrderRow> orders(UUID t, UUID o, LocalDate from, LocalDate to, String status, String type, int limit) {
    return range("""
        SELECT od.id, od.order_no, od.business_date, od.created_at, od.order_type, d.name AS table_name, od.status, u.full_name AS opened_by,
          (SELECT count(*) FROM order_items i WHERE i.order_id = od.id AND i.status = 'ACTIVE' AND i.combo_role <> 'HEADER') AS items,
          COALESCE((SELECT sum(CASE WHEN i.combo_role = 'COMPONENT' THEN i.fixed_line_amount ELSE round(i.unit_price * i.quantity, 2) END) FROM order_items i WHERE i.order_id = od.id AND i.status = 'ACTIVE'), 0) AS subtotal,
          (SELECT string_agg(b.bill_number, ', ' ORDER BY b.bill_seq) FROM bills b WHERE b.order_id = od.id AND b.status <> 'VOID') AS bills,
          COALESCE((SELECT sum(b.grand_total) FROM bills b WHERE b.order_id = od.id AND b.status <> 'VOID'), 0) AS billed,
          COALESCE((SELECT sum(p.amount) FROM payments p JOIN bills b ON b.id = p.bill_id WHERE b.order_id = od.id AND b.status <> 'VOID' AND p.status = 'SUCCESS'), 0) AS paid,
          (SELECT string_agg(DISTINCT p.method, ', ') FROM payments p JOIN bills b ON b.id = p.bill_id WHERE b.order_id = od.id AND b.status <> 'VOID' AND p.status = 'SUCCESS') AS methods
        FROM orders od LEFT JOIN dining_tables d ON d.id = od.table_id LEFT JOIN users u ON u.id = od.opened_by
        WHERE od.tenant_id = :t AND od.outlet_id = :o AND od.business_date BETWEEN :from AND :to
          AND (CAST(:st AS text) IS NULL OR od.status = CAST(:st AS text)) AND (CAST(:ty AS text) IS NULL OR od.order_type = CAST(:ty AS text))
        ORDER BY od.created_at DESC LIMIT :lim""", t, o, from, to).param("st", status).param("ty", type).param("lim", limit)
        .query((r, i) -> new OrderRow(r.getObject("id", UUID.class).toString(), r.getInt("order_no"), r.getDate("business_date").toLocalDate().toString(), r.getTimestamp("created_at").toInstant().toString(),
            r.getString("order_type"), r.getString("table_name"), r.getString("status"), r.getString("opened_by"), r.getInt("items"), money(r.getBigDecimal("subtotal")),
            r.getString("bills") == null ? "" : r.getString("bills"), money(r.getBigDecimal("billed")), money(r.getBigDecimal("paid")), r.getString("methods") == null ? "" : r.getString("methods"))).list();
  }

  @Override public List<MethodAmount> byMethod(UUID t, UUID o, LocalDate from, LocalDate to) {
    return range("SELECT p.method, sum(p.amount) AS amount FROM payments p JOIN bills b ON b.id = p.bill_id JOIN orders o ON o.id = b.order_id"
        + " WHERE b.tenant_id = :t AND b.outlet_id = :o AND o.business_date BETWEEN :from AND :to AND p.status = 'SUCCESS' AND b.status <> 'VOID' GROUP BY p.method ORDER BY sum(p.amount) DESC, p.method", t, o, from, to)
        .query((r, i) -> new MethodAmount(r.getString("method"), money(r.getBigDecimal("amount")))).list();
  }

  @Override public List<CashierPayment> byCashier(UUID t, UUID o, LocalDate from, LocalDate to) {
    return range("SELECT u.full_name AS cashier, p.method, count(*) AS payments, sum(p.amount) AS amount FROM payments p JOIN bills b ON b.id = p.bill_id JOIN orders o ON o.id = b.order_id JOIN users u ON u.id = p.created_by"
        + " WHERE b.tenant_id = :t AND b.outlet_id = :o AND o.business_date BETWEEN :from AND :to AND p.status = 'SUCCESS' AND b.status <> 'VOID' GROUP BY u.id, u.full_name, p.method ORDER BY u.full_name, p.method", t, o, from, to)
        .query((r, i) -> new CashierPayment(r.getString("cashier"), r.getString("method"), r.getInt("payments"), money(r.getBigDecimal("amount")))).list();
  }

  @Override public List<TypeAmount> byType(UUID t, UUID o, LocalDate from, LocalDate to) {
    return range("SELECT o.order_type, count(*) AS bills, sum(b.grand_total) AS amount" + BILLS + "AND b.status <> 'VOID' GROUP BY o.order_type ORDER BY sum(b.grand_total) DESC, o.order_type", t, o, from, to)
        .query((r, i) -> new TypeAmount(r.getString("order_type"), r.getInt("bills"), money(r.getBigDecimal("amount")))).list();
  }

  @Override public List<ItemSale> items(UUID t, UUID o, LocalDate from, LocalDate to, int limit) {
    return range("SELECT l.name, sum(l.quantity) AS quantity, sum(l.line_total) AS amount FROM bill_lines l JOIN bills b ON b.id = l.bill_id JOIN orders o ON o.id = b.order_id"
        + " WHERE b.tenant_id = :t AND b.outlet_id = :o AND o.business_date BETWEEN :from AND :to AND l.line_type = 'ITEM' AND b.status <> 'VOID'"
        + " GROUP BY l.name ORDER BY sum(l.line_total) DESC, l.name LIMIT :limit", t, o, from, to).param("limit", limit)
        .query((r, i) -> new ItemSale(r.getString("name"), qty(r.getBigDecimal("quantity")), money(r.getBigDecimal("amount")))).list();
  }

  @Override public List<DiscountRow> discounts(UUID t, UUID o, LocalDate from, LocalDate to) {
    return range("SELECT o.business_date, b.bill_number, b.discount_type, b.discount_value, b.discount_total, b.discount_reason" + BILLS
        + "AND b.status <> 'VOID' AND NOT b.is_complimentary AND b.discount_total > 0 ORDER BY o.business_date, b.bill_seq", t, o, from, to)
        .query((r, i) -> new DiscountRow(r.getString("business_date"), r.getString("bill_number"), r.getString("discount_type"),
            r.getBigDecimal("discount_value") == null ? null : money(r.getBigDecimal("discount_value")), money(r.getBigDecimal("discount_total")), r.getString("discount_reason"))).list();
  }

  @Override public List<VoidRow> voids(UUID t, UUID o, LocalDate from, LocalDate to) {
    return range("SELECT o.business_date, b.bill_number, b.grand_total, b.void_reason, b.voided_at" + BILLS + "AND b.status = 'VOID' ORDER BY o.business_date, b.bill_seq", t, o, from, to)
        .query((r, i) -> new VoidRow(r.getString("business_date"), r.getString("bill_number"), money(r.getBigDecimal("grand_total")), r.getString("void_reason"),
            r.getTimestamp("voided_at") == null ? null : r.getTimestamp("voided_at").toInstant().toString())).list();
  }

  @Override public List<HourRow> hourly(UUID t, UUID o, LocalDate date, String tz) {
    return range("SELECT CAST(extract(hour FROM b.generated_at AT TIME ZONE CAST(:tz AS text)) AS int) AS hour, count(*) AS bills, sum(b.grand_total) AS amount" + BILLS
        + "AND b.status <> 'VOID' GROUP BY 1 ORDER BY 1", t, o, date, date).param("tz", tz)
        .query((r, i) -> new HourRow(r.getInt("hour"), r.getInt("bills"), money(r.getBigDecimal("amount")))).list();
  }
}
