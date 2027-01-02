package app.galla.subscription;
import app.galla.subscription.SubscriptionModels.*;
import app.galla.subscription.SubscriptionPorts.*;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** JDBC adapters for all subscription ports. */
@Repository
class JdbcSubscriptionStore implements PlanRepository, SubscriptionRepository, InvoiceRepository, ClaimRepository, PlatformSettings {
  private final JdbcClient db;
  JdbcSubscriptionStore(JdbcClient db) { this.db = db; }

  private static Instant ts(ResultSet r, String c) throws SQLException { OffsetDateTime o = r.getObject(c, OffsetDateTime.class); return o == null ? null : o.toInstant(); }
  private static final RowMapper<Plan> PLAN = (r, i) -> new Plan(r.getObject("id", UUID.class), r.getString("code"), r.getString("name"), r.getString("currency_code").trim(),
      r.getBigDecimal("price_monthly"), r.getBigDecimal("price_yearly"), r.getBigDecimal("price_quarterly"), r.getInt("trial_days"), r.getInt("max_outlets"), r.getInt("max_users"), roleLimits(r.getString("role_limits")), features(r.getString("features")), r.getBoolean("active"));
  private static final RowMapper<Sub> SUB = (r, i) -> new Sub(r.getObject("id", UUID.class), r.getObject("tenant_id", UUID.class), r.getObject("plan_id", UUID.class), r.getString("billing_cycle"),
      r.getString("status"), r.getBigDecimal("price_snapshot"), r.getString("currency_code").trim(), ts(r, "trial_ends_at"), ts(r, "billing_anchor_at"), r.getInt("period_number"),
      ts(r, "current_period_start"), ts(r, "current_period_end"), r.getInt("grace_days"), r.getBoolean("cancel_at_period_end"), r.getObject("pending_plan_id", UUID.class));
  private static final RowMapper<Invoice> INV = (r, i) -> new Invoice(r.getObject("id", UUID.class), r.getObject("tenant_id", UUID.class), r.getObject("subscription_id", UUID.class),
      r.getString("invoice_number"), r.getString("plan_name"), r.getString("billing_cycle"), ts(r, "period_start"), ts(r, "period_end"), r.getBigDecimal("amount_before_tax"),
      r.getString("tax_label"), r.getBigDecimal("tax_percent"), r.getBigDecimal("tax_amount"), r.getBigDecimal("total_amount"), r.getString("currency_code").trim(), r.getString("status"), ts(r, "due_at"));
  private static final RowMapper<Claim> CLAIM = (r, i) -> new Claim(r.getObject("id", UUID.class), r.getObject("tenant_id", UUID.class), r.getObject("invoice_id", UUID.class),
      r.getString("utr"), r.getString("status"), ts(r, "created_at"), r.getString("review_note"));
  private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper();
  private static java.util.Map<String, Integer> roleLimits(String json) {
    try { return json == null ? java.util.Map.of() : JSON.readValue(json, new com.fasterxml.jackson.core.type.TypeReference<java.util.Map<String, Integer>>() {}); }
    catch (com.fasterxml.jackson.core.JsonProcessingException e) { return java.util.Map.of(); }
  }
  private static java.util.Map<String, Boolean> features(String json) {
    try { return json == null ? java.util.Map.of() : JSON.readValue(json, new com.fasterxml.jackson.core.type.TypeReference<java.util.Map<String, Boolean>>() {}); }
    catch (com.fasterxml.jackson.core.JsonProcessingException e) { return java.util.Map.of(); }
  }
  private static String json(Object o) { try { return JSON.writeValueAsString(o); } catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException(e); } }
  private static String lock(boolean l) { return l ? " FOR UPDATE" : ""; }

  // ---- plans
  @Override public Optional<Plan> findDefaultActive() { return db.sql("SELECT * FROM plans WHERE active ORDER BY sort_order, created_at LIMIT 1").query(PLAN).optional(); }
  @Override public Optional<Plan> findById(UUID id) { return db.sql("SELECT * FROM plans WHERE id=:id").param("id", id).query(PLAN).optional(); }
  @Override public List<Plan> allPlans() { return db.sql("SELECT * FROM plans ORDER BY sort_order, code").query(PLAN).list(); }
  @Override public List<Plan> activePlans() { return db.sql("SELECT * FROM plans WHERE active ORDER BY sort_order, code").query(PLAN).list(); }
  @Override public Plan create(String code, String name, BigDecimal m, BigDecimal q, BigDecimal y, int trial, int users, int outlets, java.util.Map<String, Integer> roleLimits, java.util.Map<String, Boolean> features) {
    String rl = json(roleLimits), ft = json(features);
    return db.sql("""
      INSERT INTO plans(code,name,currency_code,price_monthly,price_quarterly,price_yearly,trial_days,max_outlets,max_users,role_limits,features,sort_order)
      VALUES (:c,:n,'INR',:m,:q,:y,:t,:o,:u,CAST(:r AS jsonb),CAST(:f AS jsonb),(SELECT coalesce(max(sort_order),0)+10 FROM plans)) RETURNING *""")
      .param("c", code).param("n", name).param("m", m).param("q", q).param("y", y).param("t", trial).param("o", outlets).param("u", users).param("r", rl).param("f", ft).query(PLAN).single();
  }
  @Override public boolean inUse(UUID id) { return Boolean.TRUE.equals(db.sql("SELECT EXISTS (SELECT 1 FROM subscriptions WHERE plan_id=:id OR pending_plan_id=:id)").param("id", id).query(Boolean.class).single()); }
  @Override public boolean delete(UUID id) { return db.sql("DELETE FROM plans WHERE id=:id").param("id", id).update() > 0; }
  @Override public Optional<Plan> update(UUID id, String name, BigDecimal m, BigDecimal q, BigDecimal y, Integer trial, Integer users, Integer outlets, Boolean active, java.util.Map<String, Integer> roleLimits, java.util.Map<String, Boolean> features) {
    return db.sql("""
      UPDATE plans SET name=coalesce(:n,name), price_monthly=coalesce(:m,price_monthly), price_quarterly=coalesce(:q,price_quarterly), price_yearly=coalesce(:y,price_yearly), trial_days=coalesce(:t,trial_days),
        max_users=coalesce(:u,max_users), max_outlets=coalesce(:o,max_outlets), active=coalesce(:a,active), role_limits=coalesce(CAST(:r AS jsonb),role_limits), features=coalesce(CAST(:f AS jsonb),features), version=version+1, updated_at=now() WHERE id=:id RETURNING *""")
      .param("n", name).param("m", m).param("q", q).param("y", y).param("t", trial).param("u", users).param("o", outlets).param("a", active).param("r", roleLimits == null ? null : json(roleLimits)).param("f", features == null ? null : json(features)).param("id", id).query(PLAN).optional();
  }

  // ---- subscriptions
  @Override public void create(UUID tenantId, Plan p, Instant trialEndsAt, int graceDays) {
    // No trial: the subscription starts SUSPENDED (locked until the first payment is confirmed).
    db.sql("""
      INSERT INTO subscriptions(tenant_id,plan_id,billing_cycle,status,price_snapshot,currency_code,trial_ends_at,grace_days)
      VALUES (:t,:p,'MONTHLY',:st,:price,:c,:te,:g)""")
      .param("t", tenantId).param("p", p.id()).param("st", trialEndsAt == null ? "SUSPENDED" : "TRIALING").param("price", p.priceMonthly()).param("c", p.currency())
      .param("te", trialEndsAt == null ? null : java.sql.Timestamp.from(trialEndsAt)).param("g", graceDays).update();
  }
  @Override public Optional<Sub> findByTenant(UUID t, boolean lock) { return db.sql("SELECT * FROM subscriptions WHERE tenant_id=:t" + lock(lock)).param("t", t).query(SUB).optional(); }
  @Override public void activate(UUID id, String cycle, BigDecimal price, Instant anchor, int pn, Instant start, Instant end) {
    db.sql("""
      UPDATE subscriptions SET status='ACTIVE', billing_cycle=:c, price_snapshot=:p, billing_anchor_at=:a, period_number=:pn, current_period_start=:s, current_period_end=:e,
        suspended_at=NULL, version=version+1, updated_at=now() WHERE id=:id""")
      .param("c", cycle).param("p", price).param("a", java.sql.Timestamp.from(anchor)).param("pn", pn).param("s", java.sql.Timestamp.from(start)).param("e", java.sql.Timestamp.from(end)).param("id", id).update();
  }
  @Override public List<RestaurantRow> overviewPage(int limit, int offset) {
    return db.sql("""
      SELECT t.id, t.name, t.status AS tenant_status, t.contact_email, p.name AS plan, s.status, s.trial_ends_at, s.current_period_end, s.grace_days, s.cancel_at_period_end, t.created_at
      FROM tenants t LEFT JOIN subscriptions s ON s.tenant_id=t.id LEFT JOIN plans p ON p.id=s.plan_id ORDER BY t.created_at DESC, t.id LIMIT :l OFFSET :o""").param("l", limit).param("o", offset).query((r, i) -> {
        java.sql.Timestamp te = r.getTimestamp("trial_ends_at"), pe = r.getTimestamp("current_period_end"), ca = r.getTimestamp("created_at");
        boolean hasSub = r.getString("status") != null;
        return new RestaurantRow(r.getObject("id", UUID.class), r.getString("name"), r.getString("tenant_status"), r.getString("contact_email"), r.getString("plan"), r.getString("status"),
            te == null ? null : te.toInstant(), pe == null ? null : pe.toInstant(), hasSub ? r.getInt("grace_days") : null, hasSub ? r.getBoolean("cancel_at_period_end") : null, ca == null ? null : ca.toInstant());
      }).list();
  }

  @Override public boolean setTrialEnd(UUID id, Instant end) {
    return db.sql("UPDATE subscriptions SET trial_ends_at=:e, version=version+1, updated_at=now() WHERE id=:id AND status='TRIALING'").param("e", java.sql.Timestamp.from(end)).param("id", id).update() == 1;
  }
  @Override public void setCancelAtPeriodEnd(UUID id, boolean c) { db.sql("UPDATE subscriptions SET cancel_at_period_end=:c, version=version+1, updated_at=now() WHERE id=:id").param("c", c).param("id", id).update(); }
  @Override public boolean setTenantStatus(UUID t, String status) { return db.sql("UPDATE tenants SET status=:s, updated_at=now() WHERE id=:id").param("s", status).param("id", t).update() == 1; }

  @Override public Map<String, BigDecimal> mrrByCurrency(Instant now) {
    var out = new java.util.TreeMap<String, BigDecimal>();
    db.sql("""
      SELECT s.currency_code AS cur, sum(CASE WHEN s.billing_cycle='YEARLY' THEN s.price_snapshot/12 WHEN s.billing_cycle='QUARTERLY' THEN s.price_snapshot/3 ELSE s.price_snapshot END) AS mrr
      FROM subscriptions s JOIN tenants t ON t.id=s.tenant_id
      WHERE s.status='ACTIVE' AND t.status='ACTIVE' AND s.current_period_end > :now GROUP BY s.currency_code""").param("now", java.sql.Timestamp.from(now)).query().listOfRows()
      .forEach(r -> out.put(((String) r.get("cur")).trim(), ((BigDecimal) r.get("mrr")).setScale(2, java.math.RoundingMode.HALF_UP)));
    return out;
  }
  @Override public void setGraceDays(UUID id, int days) { db.sql("UPDATE subscriptions SET grace_days=:d, version=version+1, updated_at=now() WHERE id=:id").param("d", days).param("id", id).update(); }
  @Override public void markCancelled(UUID id) { db.sql("UPDATE subscriptions SET status='CANCELLED', version=version+1, updated_at=now() WHERE id=:id").param("id", id).update(); }
  @Override public void restart(UUID id) {
    db.sql("UPDATE subscriptions SET status=CASE WHEN billing_anchor_at IS NOT NULL AND current_period_end IS NOT NULL THEN 'ACTIVE' ELSE 'TRIALING' END, cancel_at_period_end=false, version=version+1, updated_at=now() WHERE id=:id AND status='CANCELLED'").param("id", id).update();
  }
  @Override public void setPendingPlan(UUID id, UUID planId) { db.sql("UPDATE subscriptions SET pending_plan_id=:p, version=version+1, updated_at=now() WHERE id=:id").param("p", planId).param("id", id).update(); }
  @Override public void applyPendingPlan(UUID id) { db.sql("UPDATE subscriptions SET plan_id=pending_plan_id, pending_plan_id=NULL, version=version+1, updated_at=now() WHERE id=:id AND pending_plan_id IS NOT NULL").param("id", id).update(); }
  @Override public int outletCount(UUID t) { return db.sql("SELECT count(*) FROM outlets WHERE tenant_id=:t AND status='ACTIVE'").param("t", t).query(Integer.class).single(); }

  // ---- invoices
  @Override public List<Invoice> listByTenant(UUID t) { return db.sql("SELECT * FROM subscription_invoices WHERE tenant_id=:t ORDER BY issued_at DESC LIMIT 100").param("t", t).query(INV).list(); }
  @Override public BigDecimal paidTotalSince(Instant since) { return db.sql("SELECT coalesce(sum(total_amount),0) FROM subscription_invoices WHERE status='PAID' AND paid_at >= :s").param("s", java.sql.Timestamp.from(since)).query(BigDecimal.class).single(); }
  @Override public Invoice create(Sub s, String planName, String cycle, Instant start, Instant end, BigDecimal amount, String taxLabel, BigDecimal taxPct, BigDecimal tax, Instant due) {
    String number = String.format("GL-INV-%06d", nextCounter("subscription_invoice"));
    return db.sql("""
      INSERT INTO subscription_invoices(tenant_id,subscription_id,invoice_number,plan_name,billing_cycle,period_start,period_end,amount_before_tax,tax_label,tax_percent,tax_amount,total_amount,currency_code,due_at)
      VALUES (:t,:s,:n,:pn,:c,:ps,:pe,:a,:tl,:tp,:ta,:tot,:cur,:due) RETURNING *""")
      .param("t", s.tenantId()).param("s", s.id()).param("n", number).param("pn", planName).param("c", cycle).param("ps", java.sql.Timestamp.from(start)).param("pe", java.sql.Timestamp.from(end))
      .param("a", amount).param("tl", taxLabel).param("tp", taxPct).param("ta", tax).param("tot", amount.add(tax)).param("cur", s.currency()).param("due", java.sql.Timestamp.from(due)).query(INV).single();
  }
  @Override public Optional<Invoice> findOpen(UUID t) { return db.sql("SELECT * FROM subscription_invoices WHERE tenant_id=:t AND status='DUE' ORDER BY issued_at DESC LIMIT 1").param("t", t).query(INV).optional(); }
  @Override public Optional<Invoice> findInvoice(UUID id, boolean lock) { return db.sql("SELECT * FROM subscription_invoices WHERE id=:id" + lock(lock)).param("id", id).query(INV).optional(); }
  @Override public void markPaid(UUID id) { db.sql("UPDATE subscription_invoices SET status='PAID', paid_at=now() WHERE id=:id").param("id", id).update(); }
  @Override public void voidInvoice(UUID id, String reason) { db.sql("UPDATE subscription_invoices SET status='VOID', void_reason=:r WHERE id=:id").param("r", reason).param("id", id).update(); }
  @Override public void recordPayment(UUID t, UUID inv, String method, BigDecimal amount, String ref, Instant receivedAt, String notes, UUID by) {
    db.sql("INSERT INTO subscription_payments(tenant_id,invoice_id,method,amount,reference,received_at,recorded_by,notes) VALUES (:t,:i,:m,:a,:r,:at,:b,:n)")
      .param("t", t).param("i", inv).param("m", method).param("a", amount).param("r", ref).param("at", java.sql.Timestamp.from(receivedAt)).param("b", by).param("n", notes).update();
  }
  @Override public List<Map<String, Object>> listAll(String status, UUID tenantId, int limit) {
    return db.sql("""
      SELECT i.id, i.invoice_number AS number, i.tenant_id AS "tenantId", t.name AS restaurant, i.plan_name AS "planName", i.billing_cycle AS cycle, i.status, i.total_amount::text AS total,
             i.currency_code AS currency, i.due_at AS "dueAt", i.period_start AS "periodStart", i.period_end AS "periodEnd", i.issued_at AS "createdAt"
      FROM subscription_invoices i JOIN tenants t ON t.id=i.tenant_id
      WHERE (CAST(:s AS text) IS NULL OR i.status=:s) AND (CAST(:t AS uuid) IS NULL OR i.tenant_id=:t) ORDER BY i.issued_at DESC LIMIT :l""")
      .param("s", status).param("t", tenantId).param("l", limit).query().listOfRows().stream().map(JdbcSubscriptionStore::instants).toList();
  }
  /** Rows leave the store with java.time values, so services never see java.sql types. */
  private static Map<String, Object> instants(Map<String, Object> row) {
    var out = new java.util.LinkedHashMap<String, Object>();
    row.forEach((k, v) -> out.put(k, v instanceof java.sql.Timestamp t ? t.toInstant() : v));
    return out;
  }

  // ---- claims
  @Override public Claim create(UUID t, UUID inv, String utr, UUID by) {
    return db.sql("INSERT INTO payment_claims(tenant_id,invoice_id,utr,claimed_by) VALUES (:t,:i,:u,:b) RETURNING *").param("t", t).param("i", inv).param("u", utr).param("b", by).query(CLAIM).single();
  }
  @Override public Optional<Claim> findPending(UUID inv) { return db.sql("SELECT * FROM payment_claims WHERE invoice_id=:i AND status='PENDING'").param("i", inv).query(CLAIM).optional(); }
  @Override public Optional<Claim> findClaim(UUID id, boolean lock) { return db.sql("SELECT * FROM payment_claims WHERE id=:id" + lock(lock)).param("id", id).query(CLAIM).optional(); }
  @Override public List<Map<String, Object>> list(String status) {
    return db.sql("""
      SELECT c.id, c.status, c.utr, c.created_at AS "createdAt", t.name AS restaurant, i.invoice_number AS "invoiceNumber", i.total_amount::text AS amount, i.billing_cycle AS "cycle",
             i.period_start AS "periodStart", i.period_end AS "periodEnd", c.review_note AS "reviewNote"
      FROM payment_claims c JOIN tenants t ON t.id=c.tenant_id JOIN subscription_invoices i ON i.id=c.invoice_id
      WHERE (CAST(:s AS text) IS NULL OR c.status=CAST(:s AS text)) ORDER BY c.created_at DESC LIMIT 200""").param("s", status).query().listOfRows();
  }
  @Override public void review(UUID id, String status, UUID by, String note) {
    db.sql("UPDATE payment_claims SET status=:s, reviewed_by=:b, reviewed_at=now(), review_note=:n WHERE id=:id").param("s", status).param("b", by).param("n", note).param("id", id).update();
  }

  // ---- settings and counters
  @Override public String get(String key, String fallback) { return db.sql("SELECT value FROM platform_settings WHERE key=:k").param("k", key).query(String.class).optional().orElse(fallback); }
  @Override public void put(String key, String value) {
    db.sql("INSERT INTO platform_settings(key,value) VALUES (:k,:v) ON CONFLICT (key) DO UPDATE SET value=EXCLUDED.value, updated_at=now()").param("k", key).param("v", value).update();
  }
  @Override public Map<String, String> allSettings() {
    var m = new java.util.TreeMap<String, String>();
    db.sql("SELECT key, value FROM platform_settings").query((r, i) -> { m.put(r.getString(1), r.getString(2)); return 0; }).list();
    return m;
  }
  @Override public int nextCounter(String name) {
    return db.sql("INSERT INTO platform_counters(name,last_no) VALUES (:n,1) ON CONFLICT (name) DO UPDATE SET last_no=platform_counters.last_no+1 RETURNING last_no").param("n", name).query(Integer.class).single();
  }
}
