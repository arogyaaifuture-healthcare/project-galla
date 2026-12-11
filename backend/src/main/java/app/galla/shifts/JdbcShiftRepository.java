package app.galla.shifts;

import app.galla.shifts.ShiftDtos.*;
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
class JdbcShiftRepository implements ShiftRepository {
  private final JdbcClient db;
  JdbcShiftRepository(JdbcClient db) { this.db = db; }
  private static Instant at(java.sql.ResultSet r, String c) throws java.sql.SQLException { var t = r.getTimestamp(c); return t == null ? null : t.toInstant(); }
  private static final String COLS = "SELECT s.id, s.outlet_id, s.cashier_id, c.full_name AS cashier_name, s.device_id, s.business_date, s.status, s.opened_at, s.closed_at, s.opening_float, s.counted_cash, s.expected_cash, s.variance, h.full_name AS handover_name, cb.full_name AS closed_by_name, s.note "
      + "FROM cashier_shifts s JOIN users c ON c.id=s.cashier_id LEFT JOIN users h ON h.id=s.handover_to LEFT JOIN users cb ON cb.id=s.closed_by ";
  private static Row row(java.sql.ResultSet r, int i) throws java.sql.SQLException {
    return new Row(r.getObject("id", UUID.class), r.getObject("outlet_id", UUID.class), r.getObject("cashier_id", UUID.class), r.getString("cashier_name"), r.getObject("device_id", UUID.class), r.getObject("business_date", LocalDate.class),
        r.getString("status"), at(r, "opened_at"), at(r, "closed_at"), r.getBigDecimal("opening_float"), r.getBigDecimal("counted_cash"), r.getBigDecimal("expected_cash"), r.getBigDecimal("variance"), r.getString("handover_name"), r.getString("closed_by_name"), r.getString("note"));
  }
  private static String m(BigDecimal v) { return v.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString(); }

  @Override public Optional<OutletInfo> outlet(UUID t, UUID o) {
    return db.sql("SELECT timezone, day_start_hour, shifts_required FROM outlets WHERE id=:o AND tenant_id=:t").param("o", o).param("t", t).query((r, i) -> new OutletInfo(r.getString("timezone"), r.getInt("day_start_hour"), r.getBoolean("shifts_required"))).optional();
  }
  @Override public boolean deviceInOutlet(UUID t, UUID o, UUID d) {
    return db.sql("SELECT count(*) FROM devices WHERE id=:d AND tenant_id=:t AND outlet_id=:o AND status='ACTIVE'").param("d", d).param("t", t).param("o", o).query(Integer.class).single() > 0;
  }
  @Override public boolean userInTenant(UUID t, UUID u) { return db.sql("SELECT count(*) FROM users WHERE id=:u AND tenant_id=:t AND status='ACTIVE'").param("u", u).param("t", t).query(Integer.class).single() > 0; }
  @Override public Optional<UUID> openShiftOfCashier(UUID t, UUID c) { return db.sql("SELECT id FROM cashier_shifts WHERE tenant_id=:t AND cashier_id=:c AND status='OPEN'").param("t", t).param("c", c).query(UUID.class).optional(); }
  @Override public Optional<UUID> openShiftOfDevice(UUID t, UUID d) { return db.sql("SELECT id FROM cashier_shifts WHERE tenant_id=:t AND device_id=:d AND status='OPEN'").param("t", t).param("d", d).query(UUID.class).optional(); }
  @Override public UUID insert(UUID t, UUID o, UUID device, UUID cashier, LocalDate date, BigDecimal fl, Instant now) {
    return db.sql("INSERT INTO cashier_shifts(tenant_id, outlet_id, device_id, cashier_id, business_date, opening_float, opened_at) VALUES (:t,:o,:d,:c,:bd,:f,:at) RETURNING id")
        .param("t", t).param("o", o).param("d", device).param("c", cashier).param("bd", date).param("f", fl).param("at", Timestamp.from(now)).query(UUID.class).single();
  }
  @Override public Optional<Row> lock(UUID t, UUID id) {
    db.sql("SELECT id FROM cashier_shifts WHERE id=:i AND tenant_id=:t FOR UPDATE").param("i", id).param("t", t).query(UUID.class).optional();
    return find(t, id);
  }
  @Override public Optional<Row> find(UUID t, UUID id) { return db.sql(COLS + "WHERE s.id=:i AND s.tenant_id=:t").param("i", id).param("t", t).query(JdbcShiftRepository::row).optional(); }
  @Override public Optional<Row> openOf(UUID t, UUID o, UUID c) { return db.sql(COLS + "WHERE s.tenant_id=:t AND s.outlet_id=:o AND s.cashier_id=:c AND s.status='OPEN'").param("t", t).param("o", o).param("c", c).query(JdbcShiftRepository::row).optional(); }
  @Override public List<Row> list(UUID t, UUID o, LocalDate date, UUID only) {
    return db.sql(COLS + "WHERE s.tenant_id=:t AND s.outlet_id=:o AND s.business_date=:d AND (CAST(:c AS uuid) IS NULL OR s.cashier_id=CAST(:c AS uuid)) ORDER BY s.opened_at DESC")
        .param("t", t).param("o", o).param("d", date).param("c", only).query(JdbcShiftRepository::row).list();
  }
  @Override public Totals totals(UUID t, UUID s) {
    return db.sql("""
        SELECT sh.opening_float,
          (SELECT coalesce(sum(p.amount),0) FROM payments p WHERE p.shift_id=sh.id AND p.method='CASH' AND p.status='SUCCESS') AS cash_pay,
          (SELECT coalesce(sum(p.tip_amount),0) FROM payments p WHERE p.shift_id=sh.id AND p.method='CASH' AND p.status='SUCCESS') AS cash_tips,
          (SELECT coalesce(-sum(l.amount),0) FROM customer_ledger l WHERE l.shift_id=sh.id AND l.entry_type='PAYMENT' AND l.method='CASH') AS settlements,
          (SELECT coalesce(sum(c.amount),0) FROM cash_movements c WHERE c.shift_id=sh.id AND c.kind='PAY_IN') AS pay_in,
          (SELECT coalesce(sum(n.grand_total),0) FROM credit_notes n WHERE n.shift_id=sh.id AND n.refund_method='CASH') AS refunds,
          (SELECT coalesce(sum(c.amount),0) FROM cash_movements c WHERE c.shift_id=sh.id AND c.kind='PAY_OUT') AS pay_out,
          (SELECT coalesce(sum(c.amount),0) FROM cash_movements c WHERE c.shift_id=sh.id AND c.kind='DROP') AS drops
        FROM cashier_shifts sh WHERE sh.id=:s AND sh.tenant_id=:t""").param("s", s).param("t", t)
        .query((r, i) -> new Totals(m(r.getBigDecimal("opening_float")), m(r.getBigDecimal("cash_pay")), m(r.getBigDecimal("cash_tips")), m(r.getBigDecimal("settlements")), m(r.getBigDecimal("pay_in")), m(r.getBigDecimal("refunds")),
            m(r.getBigDecimal("pay_out")), m(r.getBigDecimal("drops")))).single();
  }
  @Override public List<MethodTotal> byMethod(UUID t, UUID s) {
    return db.sql("SELECT method, count(*) AS n, sum(amount) AS total FROM payments WHERE shift_id=:s AND tenant_id=:t AND status='SUCCESS' GROUP BY method ORDER BY method").param("s", s).param("t", t)
        .query((r, i) -> new MethodTotal(r.getString("method"), r.getInt("n"), m(r.getBigDecimal("total")))).list();
  }
  @Override public List<MovementView> movements(UUID t, UUID s) {
    return db.sql("SELECT c.id, c.kind, c.amount, c.reason_code, c.note, u.full_name, c.created_at FROM cash_movements c JOIN users u ON u.id=c.created_by WHERE c.shift_id=:s AND c.tenant_id=:t ORDER BY c.created_at, c.id").param("s", s).param("t", t)
        .query((r, i) -> new MovementView(r.getObject("id", UUID.class), r.getString("kind"), m(r.getBigDecimal("amount")), r.getString("reason_code"), r.getString("note"), r.getString("full_name"), at(r, "created_at"))).list();
  }
  @Override public UUID insertMovement(UUID t, UUID o, UUID s, String kind, BigDecimal amount, String reason, String note, UUID by, Instant now) {
    return db.sql("INSERT INTO cash_movements(tenant_id, outlet_id, shift_id, kind, amount, reason_code, note, created_by, created_at) VALUES (:t,:o,:s,:k,:a,:r,:n,:by,:at) RETURNING id")
        .param("t", t).param("o", o).param("s", s).param("k", kind).param("a", amount).param("r", reason).param("n", note).param("by", by).param("at", Timestamp.from(now)).query(UUID.class).single();
  }
  @Override public void close(UUID t, UUID s, BigDecimal counted, BigDecimal expected, BigDecimal variance, UUID by, UUID handover, String note, Instant now) {
    db.sql("UPDATE cashier_shifts SET status='CLOSED', closed_at=:at, counted_cash=:c, expected_cash=:e, variance=:v, closed_by=:by, handover_to=:h, note=:n WHERE id=:s AND tenant_id=:t AND status='OPEN'")
        .param("at", Timestamp.from(now)).param("c", counted).param("e", expected).param("v", variance).param("by", by).param("h", handover).param("n", note).param("s", s).param("t", t).update();
  }
  @Override public Optional<UUID> openShiftForPayment(UUID t, UUID o, UUID c) {
    return db.sql("SELECT id FROM cashier_shifts WHERE tenant_id=:t AND outlet_id=:o AND cashier_id=:c AND status='OPEN' FOR SHARE").param("t", t).param("o", o).param("c", c).query(UUID.class).optional();
  }
}
