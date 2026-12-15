package app.galla.customers;

import app.galla.customers.CustomerDtos.*;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcReservationRepository implements ReservationRepository {
  private static final String SELECT = "SELECT r.id, r.outlet_id, r.guest_name, r.guest_phone, r.party_size, r.table_id, d.name, r.customer_id, r.reserved_for, r.reserved_until, r.duration_minutes, r.status, r.source, r.notes, r.seated_at, r.cancel_reason FROM reservations r LEFT JOIN dining_tables d ON d.id=r.table_id ";
  private final JdbcClient db;
  JdbcReservationRepository(JdbcClient db) { this.db = db; }
  private static Instant ts(java.sql.ResultSet r, String c) throws java.sql.SQLException { var t = r.getTimestamp(c); return t == null ? null : t.toInstant(); }
  private static ReservationView map(java.sql.ResultSet r, int n) throws java.sql.SQLException {
    return new ReservationView(r.getObject(1, UUID.class), r.getObject(2, UUID.class), r.getString(3), r.getString(4), r.getInt(5), r.getObject(6, UUID.class), r.getString(7), r.getObject(8, UUID.class), ts(r, "reserved_for"), ts(r, "reserved_until"), r.getInt(11), r.getString(12), r.getString(13), r.getString(14), ts(r, "seated_at"), r.getString(16));
  }
  private static String nz(String s) { return s == null || s.isBlank() ? null : s.trim(); }

  @Override public boolean tableInOutlet(UUID t, UUID o, UUID table) { return db.sql("SELECT EXISTS (SELECT 1 FROM dining_tables WHERE id=:d AND tenant_id=:t AND outlet_id=:o AND active)").param("d", table).param("t", t).param("o", o).query(Boolean.class).single(); }
  @Override public boolean customerExists(UUID t, UUID c) { return db.sql("SELECT EXISTS (SELECT 1 FROM customers WHERE id=:c AND tenant_id=:t)").param("c", c).param("t", t).query(Boolean.class).single(); }
  @Override public UUID insert(UUID t, UUID user, ReservationIn in, String phone, int duration, String source) {
    return db.sql("INSERT INTO reservations(tenant_id,outlet_id,guest_name,guest_phone,party_size,table_id,customer_id,reserved_for,duration_minutes,notes,source,created_by) VALUES (:t,:o,:g,:p,:s,:d,:c,:f,:m,:n,:src,:u) RETURNING id")
        .param("t", t).param("o", in.outletId()).param("g", in.guestName().trim()).param("p", phone, java.sql.Types.VARCHAR).param("s", in.partySize()).param("d", in.tableId(), java.sql.Types.OTHER).param("c", in.customerId(), java.sql.Types.OTHER)
        .param("f", Timestamp.from(in.reservedFor())).param("m", duration).param("n", nz(in.notes()), java.sql.Types.VARCHAR).param("src", source).param("u", user).query(UUID.class).single();
  }
  @Override public void update(UUID t, UUID id, ReservationIn in, String phone, int duration) {
    db.sql("UPDATE reservations SET guest_name=:g, guest_phone=:p, party_size=:s, table_id=:d, customer_id=:c, reserved_for=:f, duration_minutes=:m, notes=:n, updated_at=now(), version=version+1 WHERE id=:id AND tenant_id=:t")
        .param("g", in.guestName().trim()).param("p", phone, java.sql.Types.VARCHAR).param("s", in.partySize()).param("d", in.tableId(), java.sql.Types.OTHER).param("c", in.customerId(), java.sql.Types.OTHER)
        .param("f", Timestamp.from(in.reservedFor())).param("m", duration).param("n", nz(in.notes()), java.sql.Types.VARCHAR).param("id", id).param("t", t).update();
  }
  @Override public Optional<ReservationView> get(UUID t, UUID id) { return db.sql(SELECT + "WHERE r.id=:id AND r.tenant_id=:t").param("id", id).param("t", t).query(JdbcReservationRepository::map).optional(); }
  @Override public List<ReservationView> between(UUID t, UUID o, Instant from, Instant to) {
    return db.sql(SELECT + "WHERE r.tenant_id=:t AND r.outlet_id=:o AND r.reserved_for >= :f AND r.reserved_for < :to ORDER BY r.reserved_for, r.created_at").param("t", t).param("o", o).param("f", Timestamp.from(from)).param("to", Timestamp.from(to)).query(JdbcReservationRepository::map).list();
  }
  @Override public boolean move(UUID t, UUID id, String to, String[] from, Instant seatedAt, String reason) {
    return db.sql("UPDATE reservations SET status=:to, seated_at=coalesce(:sa, seated_at), cancel_reason=coalesce(:cr, cancel_reason), updated_at=now(), version=version+1 WHERE id=:id AND tenant_id=:t AND status = ANY (CAST(:from AS text[]))")
        .param("to", to).param("sa", seatedAt == null ? null : Timestamp.from(seatedAt), java.sql.Types.TIMESTAMP_WITH_TIMEZONE).param("cr", reason, java.sql.Types.VARCHAR).param("id", id).param("t", t).param("from", from).update() > 0;
  }
}
