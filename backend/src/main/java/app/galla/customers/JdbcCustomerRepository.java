package app.galla.customers;

import app.galla.customers.CustomerDtos.*;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcCustomerRepository implements CustomerRepository {
  private final JdbcClient db;
  JdbcCustomerRepository(JdbcClient db) { this.db = db; }
  private static Instant ts(java.sql.ResultSet r, String c) throws java.sql.SQLException { var t = r.getTimestamp(c); return t == null ? null : t.toInstant(); }
  private static String nz(String s) { return s == null || s.isBlank() ? null : s.trim(); }

  @Override public UUID insert(UUID t, CustomerIn in, String phone) {
    return db.sql("INSERT INTO customers(tenant_id,name,phone,email,notes,legal_name,gstin,credit_limit) VALUES (:t,:n,:p,:e,:no,:l,:g,:c) RETURNING id")
        .param("t", t).param("n", in.name().trim()).param("p", phone).param("e", nz(in.email())).param("no", nz(in.notes())).param("l", nz(in.legalName())).param("g", nz(in.gstin()))
        .param("c", in.creditLimit() == null ? BigDecimal.ZERO : in.creditLimit()).query(UUID.class).single();
  }
  @Override public void update(UUID t, UUID id, CustomerIn in, String phone) {
    db.sql("UPDATE customers SET name=:n, phone=:p, email=:e, notes=:no, legal_name=:l, gstin=:g, credit_limit=:c, updated_at=now() WHERE id=:id AND tenant_id=:t")
        .param("n", in.name().trim()).param("p", phone).param("e", nz(in.email())).param("no", nz(in.notes())).param("l", nz(in.legalName())).param("g", nz(in.gstin()))
        .param("c", in.creditLimit() == null ? BigDecimal.ZERO : in.creditLimit()).param("id", id).param("t", t).update();
  }
  @Override public boolean phoneTaken(UUID t, String phone, UUID except) {
    return db.sql("SELECT EXISTS (SELECT 1 FROM customers WHERE tenant_id=:t AND phone=:p AND (CAST(:x AS uuid) IS NULL OR id<>CAST(:x AS uuid)))").param("t", t).param("p", phone).param("x", except).query(Boolean.class).single();
  }
  @Override public Optional<CustomerView> get(UUID t, UUID id) {
    return db.sql("""
        SELECT c.id, c.name, c.phone, c.email, c.notes, c.legal_name, c.gstin, c.credit_limit,
          coalesce((SELECT sum(amount) FROM customer_ledger WHERE customer_id=c.id),0) AS balance,
          coalesce((SELECT sum(points) FROM loyalty_ledger WHERE customer_id=c.id),0) AS points,
          (SELECT count(DISTINCT b.order_id) FROM bills b JOIN orders o ON o.id=b.order_id WHERE o.customer_id=c.id AND b.status='PAID') AS visits,
          coalesce((SELECT sum(b.grand_total) FROM bills b JOIN orders o ON o.id=b.order_id WHERE o.customer_id=c.id AND b.status='PAID'),0) AS spend,
          (SELECT max(b.paid_at) FROM bills b JOIN orders o ON o.id=b.order_id WHERE o.customer_id=c.id AND b.status='PAID') AS last_visit
        FROM customers c WHERE c.id=:id AND c.tenant_id=:t""").param("id", id).param("t", t)
        .query((r, n) -> { var limit = r.getBigDecimal("credit_limit"); var bal = r.getBigDecimal("balance");
          return new CustomerView(r.getObject(1, UUID.class), r.getString(2), r.getString(3), r.getString(4), r.getString(5), r.getString(6), r.getString(7), limit, bal, limit.subtract(bal).max(BigDecimal.ZERO), r.getInt("points"), r.getInt("visits"), r.getBigDecimal("spend"), ts(r, "last_visit")); }).optional();
  }
  @Override public List<LapsedRow> lapsed(UUID t, LocalDate before, int limit) {
    return db.sql("""
        SELECT c.id, c.name, c.phone, max(o.business_date) AS last_visit, count(DISTINCT o.id) AS visits, coalesce(sum(b.grand_total),0) AS spend
        FROM customers c JOIN orders o ON o.customer_id=c.id AND o.status='PAID' LEFT JOIN bills b ON b.order_id=o.id AND b.status='PAID'
        WHERE c.tenant_id=:t GROUP BY c.id, c.name, c.phone HAVING max(o.business_date) < :before ORDER BY spend DESC, c.name LIMIT :l""")
        .param("t", t).param("before", before).param("l", limit)
        .query((r, n) -> new LapsedRow(r.getObject("id", UUID.class), r.getString("name"), r.getString("phone"), r.getObject("last_visit", LocalDate.class), r.getInt("visits"), r.getBigDecimal("spend"))).list();
  }
  @Override public List<CustomerRow> list(UUID t, String q, boolean owing, int limit) {
    return db.sql("""
        SELECT * FROM (SELECT c.id, c.name, c.phone, coalesce((SELECT sum(amount) FROM customer_ledger WHERE customer_id=c.id),0) AS balance, coalesce((SELECT sum(points) FROM loyalty_ledger WHERE customer_id=c.id),0) AS points
          FROM customers c WHERE c.tenant_id=:t AND (CAST(:q AS text) IS NULL OR c.name ILIKE '%' || :q || '%' OR c.phone LIKE '%' || :q || '%')) x
        WHERE (NOT :owing OR balance > 0) ORDER BY name LIMIT :l""").param("t", t).param("q", q).param("owing", owing).param("l", limit)
        .query((r, n) -> new CustomerRow(r.getObject(1, UUID.class), r.getString(2), r.getString(3), r.getBigDecimal(4), r.getInt(5))).list();
  }
  @Override public List<LedgerEntry> ledger(UUID t, UUID c, int limit) {
    return db.sql("SELECT l.id, l.entry_type, l.amount, b.bill_number, l.method, l.reference, l.reason, l.business_date, l.created_at FROM customer_ledger l LEFT JOIN bills b ON b.id=l.bill_id WHERE l.tenant_id=:t AND l.customer_id=:c ORDER BY l.created_at DESC, l.id LIMIT :l")
        .param("t", t).param("c", c).param("l", limit).query((r, n) -> new LedgerEntry(r.getObject(1, UUID.class), r.getString(2), r.getBigDecimal(3), r.getString(4), r.getString(5), r.getString(6), r.getString(7), r.getObject(8, LocalDate.class), ts(r, "created_at"))).list();
  }
  @Override public List<PointsEntry> points(UUID t, UUID c, int limit) {
    return db.sql("SELECT l.id, l.entry_type, l.points, b.bill_number, l.reason, l.expires_at, l.created_at FROM loyalty_ledger l LEFT JOIN bills b ON b.id=l.bill_id WHERE l.tenant_id=:t AND l.customer_id=:c ORDER BY l.created_at DESC, l.id LIMIT :l")
        .param("t", t).param("c", c).param("l", limit).query((r, n) -> new PointsEntry(r.getObject(1, UUID.class), r.getString(2), r.getInt(3), r.getString(4), r.getString(5), ts(r, "expires_at"), ts(r, "created_at"))).list();
  }
  @Override public Optional<BigDecimal> lockForCredit(UUID t, UUID c) { return db.sql("SELECT credit_limit FROM customers WHERE id=:c AND tenant_id=:t FOR UPDATE").param("c", c).param("t", t).query(BigDecimal.class).optional(); }
  @Override public BigDecimal balance(UUID c) { return db.sql("SELECT coalesce(sum(amount),0) FROM customer_ledger WHERE customer_id=:c").param("c", c).query(BigDecimal.class).single(); }
  @Override public int pointsBalance(UUID c) { return db.sql("SELECT coalesce(sum(points),0) FROM loyalty_ledger WHERE customer_id=:c").param("c", c).query(Integer.class).single(); }
  @Override public void ledgerEntry(UUID t, UUID c, UUID o, String type, BigDecimal amount, UUID bill, UUID payment, UUID cn, String method, String ref, String reason, UUID shift, LocalDate date, UUID by) {
    db.sql("INSERT INTO customer_ledger(tenant_id,customer_id,outlet_id,entry_type,amount,bill_id,payment_id,credit_note_id,method,reference,reason,shift_id,business_date,created_by) VALUES (:t,:c,:o,:ty,:a,:b,:p,:cn,:m,:r,:re,:s,:d,:by)")
        .param("t", t).param("c", c).param("o", o).param("ty", type).param("a", amount).param("b", bill).param("p", payment).param("cn", cn).param("m", method).param("r", ref)
        .param("re", reason).param("s", shift).param("d", java.sql.Date.valueOf(date)).param("by", by).update();
  }
  @Override public void pointsEntry(UUID t, UUID c, UUID o, String type, int points, UUID bill, UUID cn, Instant exp, String reason, UUID by) {
    db.sql("INSERT INTO loyalty_ledger(tenant_id,customer_id,outlet_id,entry_type,points,bill_id,credit_note_id,expires_at,reason,created_by) VALUES (:t,:c,:o,:ty,:p,:b,:cn,:e,:r,:by)")
        .param("t", t).param("c", c).param("o", o).param("ty", type).param("p", points).param("b", bill).param("cn", cn).param("e", exp == null ? null : Timestamp.from(exp)).param("r", reason).param("by", by).update();
  }
  @Override public Optional<LoyaltyView> program(UUID t) {
    return db.sql("SELECT enabled, spend_per_point, earn_on, rupees_per_point, min_redeem_points, max_redeem_percent, expiry_days FROM loyalty_programs WHERE tenant_id=:t").param("t", t)
        .query((r, n) -> new LoyaltyView(r.getBoolean(1), r.getBigDecimal(2), r.getString(3), r.getBigDecimal(4), r.getInt(5), r.getBigDecimal(6), (Integer) r.getObject(7))).optional();
  }
  @Override public void saveProgram(UUID t, LoyaltyIn in) {
    db.sql("INSERT INTO loyalty_programs(tenant_id,enabled,spend_per_point,earn_on,rupees_per_point,min_redeem_points,max_redeem_percent,expiry_days) VALUES (:t,:en,:s,:e,:r,:m,:x,:d) ON CONFLICT (tenant_id) DO UPDATE SET enabled=:en, spend_per_point=:s, earn_on=:e, rupees_per_point=:r, min_redeem_points=:m, max_redeem_percent=:x, expiry_days=:d, updated_at=now(), version=loyalty_programs.version+1")
        .param("t", t).param("en", in.enabled()).param("s", in.spendPerPoint()).param("e", in.earnOn()).param("r", in.rupeesPerPoint()).param("m", in.minRedeemPoints()).param("x", in.maxRedeemPercent()).param("d", in.expiryDays()).update();
  }
  @Override public boolean attach(UUID t, UUID order, UUID customer) {
    return db.sql("UPDATE orders o SET customer_id=CAST(:c AS uuid), updated_at=now() WHERE o.id=:o AND o.tenant_id=:t AND o.status IN ('OPEN','BILLED') AND NOT EXISTS (SELECT 1 FROM bills b WHERE b.order_id=o.id AND b.status='PAID') AND (CAST(:c AS uuid) IS NULL OR EXISTS (SELECT 1 FROM customers c WHERE c.id=CAST(:c AS uuid) AND c.tenant_id=:t))")
        .param("c", customer).param("o", order).param("t", t).update() > 0;
  }
  @Override public Optional<UUID> orderCustomer(UUID t, UUID order) { return db.sql("SELECT customer_id FROM orders WHERE id=:o AND tenant_id=:t AND customer_id IS NOT NULL").param("o", order).param("t", t).query(UUID.class).optional(); }
  @Override public Optional<BillFacts> bill(UUID t, UUID bill) {
    return db.sql("SELECT b.id, b.outlet_id, o.customer_id, b.status, b.bill_number, b.grand_total, b.subtotal, b.discount_total, o.business_date, coalesce(b.voided_by, b.generated_by) FROM bills b JOIN orders o ON o.id=b.order_id WHERE b.id=:b AND b.tenant_id=:t").param("b", bill).param("t", t)
        .query((r, n) -> new BillFacts(r.getObject(1, UUID.class), r.getObject(2, UUID.class), r.getObject(3, UUID.class), r.getString(4), r.getString(5), r.getBigDecimal(6), r.getBigDecimal(7), r.getBigDecimal(8), r.getObject(9, LocalDate.class), r.getObject(10, UUID.class))).optional();
  }
  @Override public int billPoints(UUID bill, String... types) { return db.sql("SELECT coalesce(sum(points),0) FROM loyalty_ledger WHERE bill_id=:b AND entry_type = ANY (CAST(:ty AS text[]))").param("b", bill).param("ty", types).query(Integer.class).single(); }
  @Override public BigDecimal billLedger(UUID bill, String... types) { return db.sql("SELECT coalesce(sum(amount),0) FROM customer_ledger WHERE bill_id=:b AND entry_type = ANY (CAST(:ty AS text[]))").param("b", bill).param("ty", types).query(BigDecimal.class).single(); }
  @Override public BigDecimal billOnAccount(UUID bill) { return db.sql("SELECT coalesce(sum(amount),0) FROM payments WHERE bill_id=:b AND method='ON_ACCOUNT' AND status='SUCCESS'").param("b", bill).query(BigDecimal.class).single(); }
  @Override public BigDecimal billLoyaltyAmount(UUID bill) { return db.sql("SELECT coalesce(sum(amount),0) FROM payments WHERE bill_id=:b AND method='LOYALTY' AND status='SUCCESS'").param("b", bill).query(BigDecimal.class).single(); }
  @Override public Optional<Note> creditNote(UUID t, UUID cn) { return db.sql("SELECT grand_total, created_by FROM credit_notes WHERE id=:c AND tenant_id=:t").param("c", cn).param("t", t).query((r, n) -> new Note(r.getBigDecimal(1), r.getObject(2, UUID.class))).optional(); }
  @Override public UUID tenantOf(UUID c) { return db.sql("SELECT tenant_id FROM customers WHERE id=:c").param("c", c).query(UUID.class).single(); }
  @Override public java.time.ZoneId zone(UUID t, UUID o) { return java.time.ZoneId.of(db.sql("SELECT timezone FROM outlets WHERE id=:o AND tenant_id=:t").param("o", o).param("t", t).query(String.class).single()); }
  @Override public Optional<LocalDate> businessDate(UUID t, UUID outlet, Instant now) {
    return db.sql("SELECT ((CAST(:n AS timestamptz) AT TIME ZONE timezone) - make_interval(hours => day_start_hour))::date FROM outlets WHERE id=:o AND tenant_id=:t").param("n", Timestamp.from(now)).param("o", outlet).param("t", t).query(LocalDate.class).optional();
  }
  @Override public List<UUID> customersWithExpiredPoints(Instant now) {
    return db.sql("SELECT DISTINCT customer_id FROM loyalty_ledger WHERE entry_type='EARN' AND expires_at < :n").param("n", Timestamp.from(now)).query(UUID.class).list();
  }
  @Override public int[] expiryFigures(UUID c, Instant now) {
    return db.sql("""
        SELECT coalesce(sum(points) FILTER (WHERE entry_type='EARN' AND expires_at < :n),0),
               coalesce(-sum(points) FILTER (WHERE entry_type='EXPIRE'),0),
               coalesce(-sum(points) FILTER (WHERE entry_type IN ('REDEEM','REVERSE_EARN')),0) - coalesce(sum(points) FILTER (WHERE entry_type='RESTORE_REDEEM'),0),
               coalesce(sum(points),0)
        FROM loyalty_ledger WHERE customer_id=:c""").param("c", c).param("n", Timestamp.from(now)).query((r, n) -> new int[] {r.getInt(1), r.getInt(2), r.getInt(3), r.getInt(4)}).single();
  }
  @Override public List<TokenRow> tokens(UUID t, UUID outlet) {
    return db.sql("""
        SELECT o.id, coalesce(o.token_label, '#' || o.order_no), CASE WHEN bool_and(i.kitchen_status IN ('READY','SERVED')) THEN 'READY' ELSE 'PREPARING' END, o.created_at
        FROM orders o JOIN order_items i ON i.order_id=o.id AND i.status='ACTIVE'
        WHERE o.tenant_id=:t AND o.outlet_id=:o AND o.order_type='TAKEAWAY' AND o.status <> 'CANCELLED' AND o.business_date = (SELECT max(business_date) FROM orders WHERE outlet_id=:o)
        GROUP BY o.id, o.token_label, o.order_no, o.created_at
        HAVING bool_or(i.kitchen_status <> 'SERVED') ORDER BY o.created_at LIMIT 100""").param("t", t).param("o", outlet)
        .query((r, n) -> new TokenRow(r.getObject(1, UUID.class), r.getString(2), r.getString(3), ts(r, "created_at"))).list();
  }
}
