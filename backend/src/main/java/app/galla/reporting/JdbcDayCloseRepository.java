package app.galla.reporting;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcDayCloseRepository implements DayCloseRepository {
  private static final String COLS = "id, outlet_id, business_date, status, opening_cash, expected_cash, counted_cash, cash_variance, summary::text AS summary, closed_at, email_queued_at, reopen_count";
  private static final RowMapper<Row> ROW = (r, i) -> new Row(r.getObject("id", UUID.class), r.getObject("outlet_id", UUID.class), r.getObject("business_date", LocalDate.class), r.getString("status"),
      r.getBigDecimal("opening_cash"), r.getBigDecimal("expected_cash"), r.getBigDecimal("counted_cash"), r.getBigDecimal("cash_variance"), r.getString("summary"),
      r.getTimestamp("closed_at") == null ? null : r.getTimestamp("closed_at").toInstant(), r.getTimestamp("email_queued_at") == null ? null : r.getTimestamp("email_queued_at").toInstant(), r.getInt("reopen_count"));
  private final JdbcClient db;
  JdbcDayCloseRepository(JdbcClient db) { this.db = db; }

  private static List<String> recipients(java.sql.Array a) throws SQLException { return a == null ? List.of() : Arrays.asList((String[]) a.getArray()); }

  @Override public Optional<Outlet> outlet(UUID t, UUID o) {
    return db.sql("SELECT id, name, timezone, day_start_hour, eod_email_enabled, eod_email_time, eod_email_recipients FROM outlets WHERE tenant_id = :t AND id = :o").param("t", t).param("o", o)
        .query((r, i) -> new Outlet(r.getObject("id", UUID.class), r.getString("name"), r.getString("timezone"), r.getInt("day_start_hour"), r.getBoolean("eod_email_enabled"),
            r.getTime("eod_email_time") == null ? null : r.getTime("eod_email_time").toLocalTime(), recipients(r.getArray("eod_email_recipients")))).optional();
  }
  @Override public Optional<Row> find(UUID t, UUID o, LocalDate d) {
    return db.sql("SELECT " + COLS + " FROM day_closings WHERE tenant_id = :t AND outlet_id = :o AND business_date = :d").param("t", t).param("o", o).param("d", d).query(ROW).optional();
  }
  @Override public Optional<Row> byId(UUID t, UUID id) { return db.sql("SELECT " + COLS + " FROM day_closings WHERE tenant_id = :t AND id = :id").param("t", t).param("id", id).query(ROW).optional(); }
  @Override public List<Row> recent(UUID t, UUID o, int limit) {
    return db.sql("SELECT " + COLS + " FROM day_closings WHERE tenant_id = :t AND outlet_id = :o ORDER BY business_date DESC LIMIT :n").param("t", t).param("o", o).param("n", limit).query(ROW).list();
  }
  @Override public BigDecimal lastCountedCash(UUID t, UUID o, LocalDate d) {
    return db.sql("SELECT counted_cash FROM day_closings WHERE tenant_id = :t AND outlet_id = :o AND business_date < :d AND status = 'CLOSED' AND counted_cash IS NOT NULL ORDER BY business_date DESC LIMIT 1")
        .param("t", t).param("o", o).param("d", d).query(BigDecimal.class).optional().orElse(BigDecimal.ZERO);
  }
  @Override public BigDecimal cashTaken(UUID t, UUID o, LocalDate d) {
    return db.sql("SELECT coalesce(sum(p.amount), 0) FROM payments p JOIN bills b ON b.id = p.bill_id JOIN orders od ON od.id = b.order_id"
        + " WHERE b.tenant_id = :t AND b.outlet_id = :o AND od.business_date = :d AND p.method = 'CASH' AND p.status = 'SUCCESS' AND b.status <> 'VOID'")
        .param("t", t).param("o", o).param("d", d).query(BigDecimal.class).single();
  }
  @Override public int openOrders(UUID t, UUID o, LocalDate upTo) {
    return db.sql("SELECT count(*) FROM orders WHERE tenant_id = :t AND outlet_id = :o AND business_date <= :d AND status IN ('OPEN','BILLED')").param("t", t).param("o", o).param("d", upTo).query(Integer.class).single();
  }
  @Override public int unpaidBills(UUID t, UUID o, LocalDate d) {
    return db.sql("SELECT count(*) FROM bills b JOIN orders od ON od.id = b.order_id WHERE b.tenant_id = :t AND b.outlet_id = :o AND od.business_date = :d AND b.status NOT IN ('PAID','VOID')")
        .param("t", t).param("o", o).param("d", d).query(Integer.class).single();
  }
  @Override public int openShifts(UUID t, UUID o) {
    return db.sql("SELECT count(*) FROM cashier_shifts WHERE tenant_id = :t AND outlet_id = :o AND status = 'OPEN'").param("t", t).param("o", o).query(Integer.class).single();
  }
  @Override public int unsyncedOrders(UUID t, UUID o) { return db.sql("SELECT coalesce(sum(pending_count),0) FROM devices WHERE tenant_id=:t AND outlet_id=:o AND status='ACTIVE'").param("t", t).param("o", o).query(Integer.class).single(); }
  @Override public int openNumberGaps(UUID t, UUID o) { return db.sql("SELECT count(*) FROM bill_number_gaps WHERE tenant_id=:t AND outlet_id=:o AND status='OPEN'").param("t", t).param("o", o).query(Integer.class).single(); }
  @Override public int criticalDifferences(UUID t, UUID o) { return db.sql("SELECT count(*) FROM sync_conflicts WHERE tenant_id=:t AND outlet_id=:o AND severity='CRITICAL' AND status<>'RESOLVED'").param("t", t).param("o", o).query(Integer.class).single(); }
  @Override public int pendingUpi(UUID t, UUID o, LocalDate d) {
    return db.sql("SELECT count(*) FROM payments p JOIN bills b ON b.id = p.bill_id JOIN orders od ON od.id = b.order_id WHERE b.tenant_id = :t AND b.outlet_id = :o AND od.business_date = :d AND p.method = 'UPI' AND p.status = 'PENDING' AND b.status <> 'VOID'")
        .param("t", t).param("o", o).param("d", d).query(Integer.class).single();
  }
  @Override public List<Confirmer> upiConfirmations(UUID t, UUID o, LocalDate d) {
    return db.sql("SELECT coalesce(u.full_name, 'Unknown') AS cashier, count(*) AS n, sum(p.amount) AS amount FROM payments p JOIN bills b ON b.id = p.bill_id JOIN orders od ON od.id = b.order_id LEFT JOIN users u ON u.id = p.confirmed_by"
        + " WHERE b.tenant_id = :t AND b.outlet_id = :o AND od.business_date = :d AND p.method = 'UPI' AND p.status = 'SUCCESS' AND p.confirmation = 'MANUAL' AND b.status <> 'VOID' GROUP BY coalesce(u.full_name, 'Unknown') ORDER BY sum(p.amount) DESC, 1")
        .param("t", t).param("o", o).param("d", d).query((r, i) -> new Confirmer(r.getString("cashier"), r.getInt("n"), r.getBigDecimal("amount"))).list();
  }
  @Override public Optional<UUID> close(UUID t, UUID o, LocalDate d, BigDecimal opening, BigDecimal expected, BigDecimal counted, BigDecimal variance, String summary, UUID user, Instant at, boolean forced) {
    return db.sql("""
        INSERT INTO day_closings(tenant_id, outlet_id, business_date, status, opening_cash, expected_cash, counted_cash, cash_variance, summary, closed_by, closed_at, forced)
        VALUES (:t, :o, :d, 'CLOSED', :op, :ex, :co, :va, CAST(:s AS jsonb), :u, :at, :f)
        ON CONFLICT (outlet_id, business_date) DO UPDATE SET status = 'CLOSED', opening_cash = EXCLUDED.opening_cash, expected_cash = EXCLUDED.expected_cash, counted_cash = EXCLUDED.counted_cash,
          cash_variance = EXCLUDED.cash_variance, summary = EXCLUDED.summary, closed_by = EXCLUDED.closed_by, closed_at = EXCLUDED.closed_at, forced = EXCLUDED.forced, email_queued_at = NULL
        WHERE day_closings.status = 'OPEN' RETURNING id""")
        .param("t", t).param("o", o).param("d", d).param("op", opening).param("ex", expected).param("co", counted).param("va", variance).param("s", summary).param("u", user)
        .param("at", java.sql.Timestamp.from(at)).param("f", forced).query(UUID.class).optional();
  }
  @Override public void markEmailQueued(UUID id, Instant at) { db.sql("UPDATE day_closings SET email_queued_at = :at WHERE id = :id").param("at", java.sql.Timestamp.from(at)).param("id", id).update(); }
  @Override public Optional<Integer> reopen(UUID t, UUID id, String reason, UUID user, Instant at) {
    return db.sql("UPDATE day_closings SET status = 'OPEN', reopen_count = reopen_count + 1, last_reopen_reason = :r, last_reopened_at = :at, last_reopened_by = :u, closed_at = NULL"
        + " WHERE tenant_id = :t AND id = :id AND status = 'CLOSED' RETURNING reopen_count").param("r", reason).param("at", java.sql.Timestamp.from(at)).param("u", user).param("t", t).param("id", id).query(Integer.class).optional();
  }
  @Override public boolean dateClosed(UUID t, UUID o, LocalDate d) {
    return db.sql("SELECT EXISTS (SELECT 1 FROM day_closings WHERE tenant_id = :t AND outlet_id = :o AND business_date = :d AND status = 'CLOSED')").param("t", t).param("o", o).param("d", d).query(Boolean.class).single();
  }
  @Override public boolean orderDayClosed(UUID t, UUID order) {
    return db.sql("SELECT EXISTS (SELECT 1 FROM orders od JOIN day_closings d ON d.outlet_id = od.outlet_id AND d.business_date = od.business_date WHERE od.id = :id AND od.tenant_id = :t AND d.status = 'CLOSED')")
        .param("t", t).param("id", order).query(Boolean.class).single();
  }
  @Override public List<Tenant> outletsWithEodEmail() {
    return db.sql("SELECT o.tenant_id, o.id FROM outlets o JOIN tenants t ON t.id = o.tenant_id WHERE o.eod_email_enabled AND o.eod_email_time IS NOT NULL AND o.status = 'ACTIVE' AND t.status = 'ACTIVE'")
        .query((r, i) -> new Tenant(r.getObject("tenant_id", UUID.class), r.getObject("id", UUID.class))).list();
  }
}
