package app.galla.coupons;

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcCouponRepository implements CouponRepository {
  private final JdbcClient db;
  JdbcCouponRepository(JdbcClient db) { this.db = db; }

  private static final String COLS = """
      c.id, c.outlet_id, c.code, c.description, c.discount_type, c.value, c.max_discount, c.min_bill, c.valid_from, c.valid_to, c.weekdays, c.order_types,
      c.usage_limit_total, c.usage_limit_per_customer, c.usage_limit_per_day, c.active, c.created_at,
      (SELECT count(*) FROM coupon_redemptions r WHERE r.coupon_id=c.id AND r.status='ACTIVE') AS used""";
  private static Integer intOrNull(java.sql.ResultSet r, String col) throws SQLException { int v = r.getInt(col); return r.wasNull() ? null : v; }
  private static final RowMapper<Coupon> MAP = (r, i) -> {
    var wd = new ArrayList<Integer>(); Array a = r.getArray("weekdays"); for (Object o : (Object[]) a.getArray()) wd.add(((Number) o).intValue());
    var ot = new ArrayList<String>(); Array b = r.getArray("order_types"); for (Object o : (Object[]) b.getArray()) ot.add(String.valueOf(o));
    Timestamp vf = r.getTimestamp("valid_from"), vt = r.getTimestamp("valid_to");
    return new Coupon(r.getObject("id", UUID.class), r.getObject("outlet_id", UUID.class), r.getString("code"), r.getString("description"), r.getString("discount_type"), r.getBigDecimal("value"), r.getBigDecimal("max_discount"),
        r.getBigDecimal("min_bill"), vf == null ? null : vf.toInstant(), vt == null ? null : vt.toInstant(), wd, ot, intOrNull(r, "usage_limit_total"), intOrNull(r, "usage_limit_per_customer"), intOrNull(r, "usage_limit_per_day"),
        r.getBoolean("active"), r.getInt("used"), r.getTimestamp("created_at").toInstant());
  };
  /** Array literals are built only from values the service already checked (digits 1-7, three fixed words), so they carry no user text. */
  private static String intArray(List<Integer> v) { return "{" + String.join(",", v.stream().map(String::valueOf).toList()) + "}"; }
  private static String textArray(List<String> v) { return "{" + String.join(",", v) + "}"; }
  private static Timestamp ts(java.time.Instant i) { return i == null ? null : Timestamp.from(i); }

  @Override public boolean outletExists(UUID t, UUID o) { return db.sql("SELECT count(*) FROM outlets WHERE id=:o AND tenant_id=:t").param("o", o).param("t", t).query(Integer.class).single() > 0; }
  @Override public UUID insert(UUID t, Coupon c) {
    return db.sql("""
        INSERT INTO coupons(id,tenant_id,outlet_id,code,description,discount_type,value,max_discount,min_bill,valid_from,valid_to,weekdays,order_types,usage_limit_total,usage_limit_per_customer,usage_limit_per_day)
        VALUES (gen_random_uuid(),:t,:o,:code,:d,:dt,:v,:mx,:mb,:vf,:vt,CAST(:wd AS smallint[]),CAST(:ot AS text[]),:lt,:lc,:ld) RETURNING id""")
        .param("t", t).param("o", c.outletId()).param("code", c.code()).param("d", c.description()).param("dt", c.discountType()).param("v", c.value()).param("mx", c.maxDiscount()).param("mb", c.minBill())
        .param("vf", ts(c.validFrom())).param("vt", ts(c.validTo())).param("wd", intArray(c.weekdays())).param("ot", textArray(c.orderTypes())).param("lt", c.limitTotal()).param("lc", c.limitPerCustomer()).param("ld", c.limitPerDay())
        .query(UUID.class).single();
  }
  @Override public void update(UUID t, UUID id, Coupon c) {
    db.sql("""
        UPDATE coupons SET description=:d, discount_type=:dt, value=:v, max_discount=:mx, min_bill=:mb, valid_from=:vf, valid_to=:vt, weekdays=CAST(:wd AS smallint[]), order_types=CAST(:ot AS text[]),
          usage_limit_total=:lt, usage_limit_per_customer=:lc, usage_limit_per_day=:ld, updated_at=now() WHERE id=:id AND tenant_id=:t""")
        .param("d", c.description()).param("dt", c.discountType()).param("v", c.value()).param("mx", c.maxDiscount()).param("mb", c.minBill()).param("vf", ts(c.validFrom())).param("vt", ts(c.validTo()))
        .param("wd", intArray(c.weekdays())).param("ot", textArray(c.orderTypes())).param("lt", c.limitTotal()).param("lc", c.limitPerCustomer()).param("ld", c.limitPerDay()).param("id", id).param("t", t).update();
  }
  @Override public void setActive(UUID t, UUID id, boolean active) { db.sql("UPDATE coupons SET active=:a, updated_at=now() WHERE id=:id AND tenant_id=:t").param("a", active).param("id", id).param("t", t).update(); }
  @Override public Optional<Coupon> find(UUID t, UUID id) { return db.sql("SELECT " + COLS + " FROM coupons c WHERE c.id=:id AND c.tenant_id=:t").param("id", id).param("t", t).query(MAP).optional(); }
  @Override public Optional<Coupon> findByCode(UUID t, String code) { return db.sql("SELECT " + COLS + " FROM coupons c WHERE c.tenant_id=:t AND lower(c.code)=lower(:code)").param("t", t).param("code", code).query(MAP).optional(); }
  @Override public List<Coupon> list(UUID t, UUID outlet) {
    return db.sql("SELECT " + COLS + " FROM coupons c WHERE c.tenant_id=:t AND (CAST(:o AS uuid) IS NULL OR c.outlet_id IS NULL OR c.outlet_id=CAST(:o AS uuid)) ORDER BY c.active DESC, lower(c.code)").param("t", t).param("o", outlet).query(MAP).list();
  }

  @Override public int activeTotal(UUID t, UUID c) { return db.sql("SELECT count(*) FROM coupon_redemptions WHERE tenant_id=:t AND coupon_id=:c AND status='ACTIVE'").param("t", t).param("c", c).query(Integer.class).single(); }
  @Override public int activeToday(UUID t, UUID c, UUID o, LocalDate d) {
    return db.sql("SELECT count(*) FROM coupon_redemptions WHERE tenant_id=:t AND coupon_id=:c AND outlet_id=:o AND business_date=:d AND status='ACTIVE'").param("t", t).param("c", c).param("o", o).param("d", d).query(Integer.class).single();
  }
  @Override public int activeForCustomer(UUID t, UUID c, UUID cust) { return db.sql("SELECT count(*) FROM coupon_redemptions WHERE tenant_id=:t AND coupon_id=:c AND customer_id=:u AND status='ACTIVE'").param("t", t).param("c", c).param("u", cust).query(Integer.class).single(); }
  @Override public Optional<UUID> customerByPhone(UUID t, String phone) { return db.sql("SELECT id FROM customers WHERE tenant_id=:t AND phone=:p").param("t", t).param("p", phone).query(UUID.class).optional(); }
  @Override public UUID ensureCustomer(UUID t, String phone, String name) {
    return db.sql("""
        INSERT INTO customers(id,tenant_id,name,phone) VALUES (gen_random_uuid(),:t,:n,:p)
        ON CONFLICT (tenant_id, phone) DO UPDATE SET updated_at=customers.updated_at RETURNING id""").param("t", t).param("n", name).param("p", phone).query(UUID.class).single();
  }
  @Override public void insertRedemption(UUID t, UUID coupon, UUID outlet, UUID bill, UUID customer, LocalDate date, BigDecimal amount) {
    db.sql("INSERT INTO coupon_redemptions(id,tenant_id,coupon_id,outlet_id,bill_id,customer_id,business_date,discount_amount) VALUES (gen_random_uuid(),:t,:c,:o,:b,CAST(:u AS uuid),:d,:a)")
        .param("t", t).param("c", coupon).param("o", outlet).param("b", bill).param("u", customer).param("d", date).param("a", amount).update();
  }
}
