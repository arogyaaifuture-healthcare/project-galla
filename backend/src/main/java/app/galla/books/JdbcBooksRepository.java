package app.galla.books;

import java.math.BigDecimal;
import java.sql.Date;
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
class JdbcBooksRepository implements BooksRepository {
  private final JdbcClient db;
  JdbcBooksRepository(JdbcClient db) { this.db = db; }

  private static LocalDate d(Date x) { return x == null ? null : x.toLocalDate(); }
  private static final String PURCHASE_DATE = "coalesce(g.invoice_date, (g.received_at AT TIME ZONE o.timezone)::date)";
  /** What has been paid against a goods receipt (voided payments do not count). */
  private static final String ALLOC = "coalesce((SELECT sum(a.amount) FROM vendor_payment_allocations a JOIN vendor_payments p ON p.id = a.payment_id AND p.voided_at IS NULL WHERE a.grn_id = g.id), 0)";

  @Override public String outletName(UUID t, UUID o) {
    return db.sql("SELECT name FROM outlets WHERE id=:o AND tenant_id=:t").param("o", o).param("t", t).query(String.class).optional().orElse("");
  }
  @Override public String outletCode(UUID t, UUID o) {
    return db.sql("SELECT code FROM outlets WHERE id=:o AND tenant_id=:t").param("o", o).param("t", t).query(String.class).optional().orElse("");
  }
  @Override public boolean outletExists(UUID t, UUID o) {
    return db.sql("SELECT EXISTS (SELECT 1 FROM outlets WHERE tenant_id = :t AND id = :o)").param("t", t).param("o", o).query(Boolean.class).single();
  }

  private static final org.springframework.jdbc.core.RowMapper<Expense> EXP = (r, i) -> new Expense(r.getObject("id", UUID.class), d(r.getDate("expense_date")), r.getString("category"), r.getString("vendor"),
      r.getBigDecimal("amount"), r.getBigDecimal("gst_amount"), r.getString("paid_via"), r.getString("note"), r.getString("bill_ref"), r.getTimestamp("voided_at") != null, r.getString("void_reason"));

  @Override public UUID insertExpense(NewExpense e) {
    return db.sql("""
        INSERT INTO expenses (tenant_id, outlet_id, expense_date, category, vendor, amount, gst_amount, paid_via, note, bill_ref, created_by)
        VALUES (:t, :o, :d, :c, :v, :a, :g, :p, :n, :b, :u) RETURNING id""")
        .param("t", e.tenant()).param("o", e.outlet()).param("d", e.date()).param("c", e.category()).param("v", e.vendor()).param("a", e.amount()).param("g", e.gst())
        .param("p", e.paidVia()).param("n", e.note()).param("b", e.billRef()).param("u", e.by()).query(UUID.class).single();
  }
  @Override public List<Expense> expenses(UUID t, UUID o, LocalDate from, LocalDate to, boolean includeVoided, int limit) {
    return db.sql("SELECT * FROM expenses WHERE tenant_id=:t AND outlet_id=:o AND expense_date BETWEEN :f AND :to" + (includeVoided ? "" : " AND voided_at IS NULL") + " ORDER BY expense_date DESC, created_at DESC LIMIT :lim")
        .param("t", t).param("o", o).param("f", from).param("to", to).param("lim", limit).query(EXP).list();
  }
  @Override public Optional<Expense> expense(UUID t, UUID id) { return db.sql("SELECT * FROM expenses WHERE tenant_id=:t AND id=:id").param("t", t).param("id", id).query(EXP).optional(); }
  @Override public boolean voidExpense(UUID t, UUID id, UUID by, String reason, Instant now) {
    return db.sql("UPDATE expenses SET voided_at=:now, voided_by=:u, void_reason=:r WHERE tenant_id=:t AND id=:id AND voided_at IS NULL")
        .param("now", Timestamp.from(now)).param("u", by).param("r", reason).param("t", t).param("id", id).update() > 0;
  }
  @Override public List<CategoryTotal> expenseTotals(UUID t, UUID o, LocalDate from, LocalDate to) {
    return db.sql("SELECT category, sum(amount - gst_amount) AS net, sum(gst_amount) AS gst FROM expenses WHERE tenant_id=:t AND outlet_id=:o AND voided_at IS NULL AND expense_date BETWEEN :f AND :to GROUP BY category ORDER BY net DESC")
        .param("t", t).param("o", o).param("f", from).param("to", to).query((r, i) -> new CategoryTotal(r.getString(1), r.getBigDecimal(2), r.getBigDecimal(3))).list();
  }
  @Override public List<MethodTotal> expensesByMethod(UUID t, UUID o, LocalDate from, LocalDate to) {
    return db.sql("SELECT paid_via, sum(amount) FROM expenses WHERE tenant_id=:t AND outlet_id=:o AND voided_at IS NULL AND expense_date BETWEEN :f AND :to GROUP BY paid_via")
        .param("t", t).param("o", o).param("f", from).param("to", to).query((r, i) -> new MethodTotal(r.getString(1), r.getBigDecimal(2))).list();
  }

  @Override public List<Purchase> purchases(UUID t, UUID o, LocalDate from, LocalDate to) {
    return db.sql("SELECT " + PURCHASE_DATE + " AS dt, g.grn_number, v.name, g.invoice_number, g.subtotal, g.tax_total, g.total_amount FROM goods_receipts g JOIN vendors v ON v.id = g.vendor_id JOIN outlets o ON o.id = g.outlet_id"
        + " WHERE g.tenant_id=:t AND g.outlet_id=:o AND g.status='POSTED' AND " + PURCHASE_DATE + " BETWEEN :f AND :to ORDER BY dt, g.grn_number LIMIT 5000")
        .param("t", t).param("o", o).param("f", from).param("to", to)
        .query((r, i) -> new Purchase(d(r.getDate("dt")), r.getString("grn_number"), r.getString("name"), r.getString("invoice_number"), r.getBigDecimal("subtotal"), r.getBigDecimal("tax_total"), r.getBigDecimal("total_amount"))).list();
  }
  @Override public List<VendorPay> vendorPayments(UUID t, UUID o, LocalDate from, LocalDate to) {
    return db.sql("SELECT p.paid_on, v.name, p.method, p.reference, p.amount FROM vendor_payments p JOIN vendors v ON v.id = p.vendor_id WHERE p.tenant_id=:t AND (p.outlet_id=:o OR p.outlet_id IS NULL) AND p.voided_at IS NULL AND p.paid_on BETWEEN :f AND :to ORDER BY p.paid_on, p.created_at LIMIT 5000")
        .param("t", t).param("o", o).param("f", from).param("to", to).query((r, i) -> new VendorPay(d(r.getDate(1)), r.getString(2), r.getString(3), r.getString(4), r.getBigDecimal(5))).list();
  }
  @Override public BigDecimal purchaseReturns(UUID t, UUID o, LocalDate from, LocalDate to) {
    return db.sql("SELECT coalesce(sum(r.credit_amount), 0) FROM purchase_returns r JOIN outlets o ON o.id = r.outlet_id WHERE r.tenant_id=:t AND r.outlet_id=:o AND r.status='POSTED' AND (r.posted_at AT TIME ZONE o.timezone)::date BETWEEN :f AND :to")
        .param("t", t).param("o", o).param("f", from).param("to", to).query(BigDecimal.class).single();
  }

  @Override public List<VendorBalance> vendorBalances(UUID t, UUID o, LocalDate today) {
    String unpaid = "g.tenant_id=:t AND g.vendor_id=v.id AND g.outlet_id=:o AND g.status='POSTED' AND g.total_amount > " + ALLOC;
    return db.sql("""
        SELECT v.id, v.name,
          coalesce((SELECT sum(g.total_amount) FROM goods_receipts g WHERE g.tenant_id=:t AND g.vendor_id=v.id AND g.outlet_id=:o AND g.status='POSTED'), 0)
            - coalesce((SELECT sum(r.credit_amount) FROM purchase_returns r WHERE r.tenant_id=:t AND r.vendor_id=v.id AND r.outlet_id=:o AND r.status='POSTED'), 0) AS billed,
          coalesce((SELECT sum(p.amount) FROM vendor_payments p WHERE p.tenant_id=:t AND p.vendor_id=v.id AND p.voided_at IS NULL AND (p.outlet_id=:o OR p.outlet_id IS NULL)), 0) AS paid,
          coalesce((SELECT sum(g.total_amount - %1$s) FROM goods_receipts g WHERE %2$s AND g.due_date < :today), 0) AS overdue,
          (SELECT min(g.due_date) FROM goods_receipts g WHERE %2$s AND g.due_date IS NOT NULL) AS oldest
        FROM vendors v WHERE v.tenant_id=:t ORDER BY v.name LIMIT 500""".formatted(ALLOC, unpaid))
        .param("t", t).param("o", o).param("today", today)
        .query((r, i) -> new VendorBalance(r.getObject(1, UUID.class), r.getString(2), r.getBigDecimal(3), r.getBigDecimal(4), r.getBigDecimal(5), d(r.getDate(6)))).list();
  }
  @Override public List<CustomerBalance> customerBalances(UUID t, int limit) {
    return db.sql("SELECT c.name, c.phone, sum(l.amount) AS bal FROM customers c JOIN customer_ledger l ON l.customer_id = c.id WHERE c.tenant_id=:t GROUP BY c.id, c.name, c.phone HAVING sum(l.amount) > 0 ORDER BY bal DESC LIMIT :lim")
        .param("t", t).param("lim", limit).query((r, i) -> new CustomerBalance(r.getString(1), r.getString(2), r.getBigDecimal(3))).list();
  }
  @Override public Set<LocalDate> closedDays(UUID t, UUID o, LocalDate from, LocalDate to) {
    return new HashSet<>(db.sql("SELECT business_date FROM day_closings WHERE tenant_id=:t AND outlet_id=:o AND status='CLOSED' AND business_date BETWEEN :f AND :to")
        .param("t", t).param("o", o).param("f", from).param("to", to).query((r, i) -> d(r.getDate(1))).list());
  }
  @Override public LocalDate today(UUID t, UUID o, Instant now) {
    return db.sql("SELECT ((CAST(:now AS timestamptz) AT TIME ZONE o.timezone) - make_interval(hours => o.day_start_hour))::date FROM outlets o WHERE o.tenant_id=:t AND o.id=:o")
        .param("now", Timestamp.from(now)).param("t", t).param("o", o).query((r, i) -> d(r.getDate(1))).single();
  }
}
