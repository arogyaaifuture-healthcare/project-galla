package app.galla.integration;
import app.galla.integration.ReconDtos.ManualRow;
import app.galla.integration.ReconDtos.PayoutView;
import app.galla.integration.ReconDtos.Row;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcReconciliationRepository implements ReconciliationRepository {
  private static final String BILL_TOTAL = "(SELECT coalesce(sum(b.grand_total), 0) FROM bills b WHERE b.order_id = %s AND b.status <> 'VOID')";
  private final JdbcClient db;
  JdbcReconciliationRepository(JdbcClient db) { this.db = db; }
  private static String money(BigDecimal v) { return v == null ? null : v.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString(); }

  @Override public Optional<Account> account(UUID t, UUID accountId) {
    return db.sql("SELECT id, outlet_id, display_name, provider FROM integration_accounts WHERE id=:a AND tenant_id=:t").param("a", accountId).param("t", t)
        .query((r, i) -> new Account(r.getObject("id", UUID.class), r.getObject("outlet_id", UUID.class), r.getString("display_name"), r.getString("provider"))).optional();
  }
  @Override public Optional<Settled> order(UUID t, UUID id) {
    return db.sql("SELECT id, integration_account_id, external_order_id, status FROM external_orders WHERE id=:i AND tenant_id=:t").param("i", id).param("t", t)
        .query((r, i) -> new Settled(r.getObject("id", UUID.class), r.getObject("integration_account_id", UUID.class), r.getString("external_order_id"), r.getString("status"))).optional();
  }
  @Override public void setSettlement(UUID t, UUID id, BigDecimal percent, BigDecimal commission, BigDecimal settlement, UUID by) {
    db.sql("UPDATE external_orders SET commission_percent=COALESCE(:p, commission_percent), commission_amount=COALESCE(:c, commission_amount), settlement_amount=COALESCE(:s, settlement_amount), settlement_entered_by=:by, updated_at=now(), version=version+1 WHERE id=:i AND tenant_id=:t")
        .param("p", percent).param("c", commission).param("s", settlement).param("by", by).param("i", id).param("t", t).update();
  }
  @Override public UUID insertPayout(UUID t, Account a, LocalDate from, LocalDate to, BigDecimal amount, String reference, String notes, UUID by) {
    return db.sql("INSERT INTO partner_payouts (tenant_id, outlet_id, integration_account_id, period_from, period_to, amount_received, reference, notes, entered_by) VALUES (:t,:o,:a,:f,:to,:m,:r,:n,:by) RETURNING id")
        .param("t", t).param("o", a.outletId()).param("a", a.id()).param("f", from).param("to", to).param("m", amount).param("r", reference).param("n", notes).param("by", by).query(UUID.class).single();
  }
  private static PayoutView payout(ResultSet r, int i) throws SQLException {
    return new PayoutView(r.getObject("id", UUID.class), r.getObject("integration_account_id", UUID.class), r.getObject("period_from", LocalDate.class), r.getObject("period_to", LocalDate.class),
        money(r.getBigDecimal("amount_received")), r.getString("reference"), r.getString("notes"), r.getTimestamp("created_at").toInstant());
  }
  @Override public List<PayoutView> payouts(UUID t, UUID accountId) {
    return db.sql("SELECT id, integration_account_id, period_from, period_to, amount_received, reference, notes, created_at FROM partner_payouts WHERE tenant_id=:t AND integration_account_id=:a ORDER BY period_to DESC, created_at DESC LIMIT 200")
        .param("t", t).param("a", accountId).query(JdbcReconciliationRepository::payout).list();
  }
  private static final String ROW_SELECT = "SELECT o.id, o.external_order_id, ord.business_date, o.status, o.provider_order_total, " + String.format(BILL_TOTAL, "o.order_id") + " AS bill_total, o.commission_percent, o.commission_amount, o.settlement_amount "
      + "FROM external_orders o JOIN orders ord ON ord.id = o.order_id ";
  private static Row row(ResultSet r, int i) throws SQLException {
    return new Row(r.getObject("id", UUID.class), r.getString("external_order_id"), r.getObject("business_date", LocalDate.class), r.getString("status"), money(r.getBigDecimal("provider_order_total")),
        money(r.getBigDecimal("bill_total")), money(r.getBigDecimal("commission_percent")), money(r.getBigDecimal("commission_amount")), money(r.getBigDecimal("settlement_amount")));
  }
  @Override public Optional<Row> row(UUID t, UUID id) { return db.sql(ROW_SELECT + "WHERE o.tenant_id=:t AND o.id=:i").param("t", t).param("i", id).query(JdbcReconciliationRepository::row).optional(); }
  @Override public Optional<PayoutView> payout(UUID t, UUID id) {
    return db.sql("SELECT id, integration_account_id, period_from, period_to, amount_received, reference, notes, created_at FROM partner_payouts WHERE tenant_id=:t AND id=:i").param("t", t).param("i", id).query(JdbcReconciliationRepository::payout).optional();
  }
  @Override public List<Row> orders(UUID t, UUID accountId, LocalDate from, LocalDate to) {
    return db.sql(ROW_SELECT + "WHERE o.tenant_id=:t AND o.integration_account_id=:a AND ord.business_date BETWEEN :f AND :to ORDER BY ord.business_date, o.received_at LIMIT 5000")
        .param("t", t).param("a", accountId).param("f", from).param("to", to).query(JdbcReconciliationRepository::row).list();
  }
  @Override public List<ManualRow> manualOrders(UUID t, Account a, LocalDate from, LocalDate to) {
    return db.sql("SELECT ord.external_ref, ord.business_date, " + String.format(BILL_TOTAL, "ord.id") + " AS bill_total FROM orders ord "
        + "WHERE ord.tenant_id=:t AND ord.outlet_id=:o AND ord.order_source='PARTNER' AND lower(ord.partner_name)=lower(:n) AND ord.status <> 'CANCELLED' AND ord.business_date BETWEEN :f AND :to "
        + "AND NOT EXISTS (SELECT 1 FROM external_orders e WHERE e.order_id = ord.id) ORDER BY ord.business_date, ord.created_at LIMIT 5000")
        .param("t", t).param("o", a.outletId()).param("n", a.displayName()).param("f", from).param("to", to)
        .query((r, i) -> new ManualRow(r.getString("external_ref"), r.getObject("business_date", LocalDate.class), money(r.getBigDecimal("bill_total")))).list();
  }
  @Override public BigDecimal payoutTotal(UUID t, UUID accountId, LocalDate from, LocalDate to) {
    return db.sql("SELECT coalesce(sum(amount_received), 0) FROM partner_payouts WHERE tenant_id=:t AND integration_account_id=:a AND period_from >= :f AND period_to <= :to").param("t", t).param("a", accountId).param("f", from).param("to", to).query(BigDecimal.class).single();
  }
  @Override public int payoutCount(UUID t, UUID accountId, LocalDate from, LocalDate to) {
    return db.sql("SELECT count(*) FROM partner_payouts WHERE tenant_id=:t AND integration_account_id=:a AND period_from >= :f AND period_to <= :to").param("t", t).param("a", accountId).param("f", from).param("to", to).query(Integer.class).single();
  }
}
