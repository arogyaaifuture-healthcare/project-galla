package app.galla.delivery;

import app.galla.delivery.DeliveryDtos.*;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcDeliveryRepository implements DeliveryRepository {
  private static final String VIEW = """
      SELECT d.id, d.order_id, o.order_no, d.status, d.customer_name, d.customer_phone, d.address_text, d.dest_lat, d.dest_lng, d.distance_km, d.charge_override, d.rider_id, r.name, r.rider_type, d.eta_minutes,
        d.tracking_token, (o.order_source = 'PARTNER'), o.partner_name, o.external_ref, d.created_at
      FROM deliveries d JOIN orders o ON o.id=d.order_id LEFT JOIN riders r ON r.id=d.rider_id\s""";
  private final JdbcClient db;
  JdbcDeliveryRepository(JdbcClient db) { this.db = db; }
  private static Instant ts(java.sql.ResultSet r, String c) throws java.sql.SQLException { var t = r.getTimestamp(c); return t == null ? null : t.toInstant(); }
  private static String plain(BigDecimal b) { return b == null ? null : b.toPlainString(); }
  private static String nz(String s) { return s == null || s.isBlank() ? null : s.trim(); }
  private static BigDecimal dec(String s) { return s == null || s.isBlank() ? null : new BigDecimal(s); }
  private static DeliveryView map(java.sql.ResultSet r, int n) throws java.sql.SQLException {
    return new DeliveryView(r.getObject(1, UUID.class), r.getObject(2, UUID.class), r.getInt(3), r.getString(4), r.getString(5), r.getString(6), r.getString(7), r.getBigDecimal(8), r.getBigDecimal(9), plain(r.getBigDecimal(10)), plain(r.getBigDecimal(11)),
        r.getObject(12, UUID.class), r.getString(13), r.getString(14), (Integer) r.getObject(15), r.getString(16), r.getBoolean(17), r.getString(18), r.getString(19), ts(r, "created_at"), List.of());
  }
  private static final String ROW = "SELECT id, outlet_id, order_id, status, rider_id, dest_lat, dest_lng, distance_km, charge_override, updated_at, arriving_notified FROM deliveries ";
  private static Row row(java.sql.ResultSet r, int n) throws java.sql.SQLException {
    return new Row(r.getObject(1, UUID.class), r.getObject(2, UUID.class), r.getObject(3, UUID.class), r.getString(4), r.getObject(5, UUID.class), r.getBigDecimal(6), r.getBigDecimal(7), r.getBigDecimal(8), r.getBigDecimal(9), ts(r, "updated_at"), r.getBoolean(11));
  }

  @Override public Optional<OrderFacts> order(UUID t, UUID id) {
    return db.sql("SELECT id, outlet_id, order_no, order_type, status, order_source FROM orders WHERE id=:i AND tenant_id=:t").param("i", id).param("t", t)
        .query((r, n) -> new OrderFacts(r.getObject(1, UUID.class), r.getObject(2, UUID.class), r.getInt(3), r.getString(4), r.getString(5), r.getString(6))).optional();
  }
  @Override public boolean outletExists(UUID t, UUID o) { return db.sql("SELECT EXISTS (SELECT 1 FROM outlets WHERE id=:o AND tenant_id=:t)").param("o", o).param("t", t).query(Boolean.class).single(); }
  @Override public Optional<DeliverySettingsView> settings(UUID t, UUID o) {
    return db.sql("""
        SELECT o.delivery_charge_mode, o.delivery_flat_charge, o.delivery_free_above, o.delivery_max_radius_km, o.delivery_distance_factor, o.delivery_tax_profile_id, o.latitude, o.longitude,
          coalesce(n.arriving_radius_m, 150), coalesce(n.avg_speed_kmph, 20)
        FROM outlets o LEFT JOIN outlet_notification_settings n ON n.outlet_id=o.id WHERE o.id=:o AND o.tenant_id=:t""").param("o", o).param("t", t)
        .query((r, n) -> new DeliverySettingsView(r.getString(1), plain(r.getBigDecimal(2)), plain(r.getBigDecimal(3)), plain(r.getBigDecimal(4)), plain(r.getBigDecimal(5)), r.getObject(6, UUID.class), r.getBigDecimal(7), r.getBigDecimal(8), r.getInt(9), r.getInt(10))).optional();
  }
  @Override public boolean taxProfileOk(UUID t, UUID p) { return db.sql("SELECT EXISTS (SELECT 1 FROM tax_profiles WHERE id=:p AND tenant_id=:t)").param("p", p).param("t", t).query(Boolean.class).single(); }
  @Override public void saveSettings(UUID t, UUID o, DeliverySettingsIn in) {
    db.sql("UPDATE outlets SET delivery_charge_mode=:m, delivery_flat_charge=:f, delivery_free_above=:fa, delivery_max_radius_km=:mr, delivery_distance_factor=:df, delivery_tax_profile_id=:tp, latitude=:la, longitude=:lo, updated_at=now() WHERE id=:o AND tenant_id=:t")
        .param("m", in.mode()).param("f", in.flatCharge() == null || in.flatCharge().isBlank() ? BigDecimal.ZERO : new BigDecimal(in.flatCharge())).param("fa", dec(in.freeAbove())).param("mr", dec(in.maxRadiusKm())).param("df", new BigDecimal(in.distanceFactor()))
        .param("tp", in.taxProfileId()).param("la", in.latitude()).param("lo", in.longitude()).param("o", o).param("t", t).update();
  }
  @Override public List<DeliverySlabView> slabs(UUID o) {
    return db.sql("SELECT from_km, to_km, charge FROM delivery_charge_slabs WHERE outlet_id=:o ORDER BY from_km").param("o", o).query((r, n) -> new DeliverySlabView(plain(r.getBigDecimal(1)), plain(r.getBigDecimal(2)), plain(r.getBigDecimal(3)))).list();
  }
  @Override public void replaceSlabs(UUID t, UUID o, List<DeliverySlabIn> slabs) {
    db.sql("DELETE FROM delivery_charge_slabs WHERE outlet_id=:o AND tenant_id=:t").param("o", o).param("t", t).update();
    for (var s : slabs) db.sql("INSERT INTO delivery_charge_slabs(id,tenant_id,outlet_id,from_km,to_km,charge) VALUES (gen_random_uuid(),:t,:o,:f,:to,:c)").param("t", t).param("o", o).param("f", new BigDecimal(s.fromKm())).param("to", new BigDecimal(s.toKm())).param("c", new BigDecimal(s.charge())).update();
  }

  @Override public boolean riderUserOk(UUID t, UUID u) { return db.sql("SELECT EXISTS (SELECT 1 FROM users WHERE id=:u AND tenant_id=:t AND role='RIDER')").param("u", u).param("t", t).query(Boolean.class).single(); }
  @Override public UUID insertRider(UUID t, RiderIn in) {
    return db.sql("INSERT INTO riders(id,tenant_id,outlet_id,user_id,name,phone,vehicle,status,active,rider_type,partner_name) VALUES (gen_random_uuid(),:t,:o,:u,:n,:p,:v,:s,:a,:rt,:pn) RETURNING id")
        .param("t", t).param("o", in.outletId()).param("u", in.userId()).param("n", in.name().trim()).param("p", in.phone().trim()).param("v", nz(in.vehicle())).param("s", in.status() == null ? "AVAILABLE" : in.status()).param("a", in.active() == null || in.active()).param("rt", in.riderType()).param("pn", nz(in.partnerName())).query(UUID.class).single();
  }
  @Override public void updateRider(UUID t, UUID id, RiderIn in) {
    db.sql("UPDATE riders SET user_id=:u, name=:n, phone=:p, vehicle=:v, rider_type=:rt, partner_name=:pn, active=:a, status=coalesce(:s, status) WHERE id=:i AND tenant_id=:t")
        .param("u", in.userId()).param("n", in.name().trim()).param("p", in.phone().trim()).param("v", nz(in.vehicle())).param("rt", in.riderType()).param("pn", nz(in.partnerName())).param("a", in.active() == null || in.active()).param("s", in.status()).param("i", id).param("t", t).update();
  }
  private static RiderView riderView(java.sql.ResultSet r, int n) throws java.sql.SQLException {
    return new RiderView(r.getObject(1, UUID.class), r.getObject(2, UUID.class), r.getString(3), r.getString(4), r.getString(5), r.getString(6), r.getString(7), r.getObject(8, UUID.class), r.getBoolean(9), r.getString(10));
  }
  private static final String RIDER = "SELECT id, outlet_id, name, phone, vehicle, rider_type, partner_name, user_id, active, status FROM riders ";
  @Override public Optional<RiderView> rider(UUID t, UUID id) { return db.sql(RIDER + "WHERE id=:i AND tenant_id=:t").param("i", id).param("t", t).query(JdbcDeliveryRepository::riderView).optional(); }
  @Override public List<RiderView> riders(UUID t, UUID o) { return db.sql(RIDER + "WHERE tenant_id=:t AND outlet_id=:o ORDER BY active DESC, name").param("t", t).param("o", o).query(JdbcDeliveryRepository::riderView).list(); }
  private static RiderRow riderRow(java.sql.ResultSet r, int n) throws java.sql.SQLException { return new RiderRow(r.getObject(1, UUID.class), r.getObject(2, UUID.class), r.getString(3), r.getString(4), r.getObject(5, UUID.class), r.getBoolean(6), r.getString(7)); }
  @Override public Optional<RiderRow> lockRider(UUID t, UUID id) { return db.sql("SELECT id, outlet_id, name, rider_type, user_id, active, status FROM riders WHERE id=:i AND tenant_id=:t FOR UPDATE").param("i", id).param("t", t).query(JdbcDeliveryRepository::riderRow).optional(); }
  @Override public Optional<RiderRow> riderOfUser(UUID t, UUID u) { return db.sql("SELECT id, outlet_id, name, rider_type, user_id, active, status FROM riders WHERE user_id=:u AND tenant_id=:t AND active ORDER BY name LIMIT 1").param("u", u).param("t", t).query(JdbcDeliveryRepository::riderRow).optional(); }
  @Override public void setRiderStatus(UUID id, String status) { db.sql("UPDATE riders SET status=:s WHERE id=:i").param("s", status).param("i", id).update(); }

  @Override public Optional<Row> forOrder(UUID t, UUID o) { return db.sql(ROW + "WHERE order_id=:o AND tenant_id=:t").param("o", o).param("t", t).query(JdbcDeliveryRepository::row).optional(); }
  @Override public Optional<Row> lock(UUID t, UUID id) { return db.sql(ROW + "WHERE id=:i AND tenant_id=:t FOR UPDATE").param("i", id).param("t", t).query(JdbcDeliveryRepository::row).optional(); }
  @Override public UUID insert(UUID t, OrderFacts o, DeliveryIn in, BigDecimal distance, String token) {
    return db.sql("INSERT INTO deliveries(id,tenant_id,outlet_id,order_id,customer_name,customer_phone,address_text,dest_lat,dest_lng,status,tracking_token,distance_km) VALUES (gen_random_uuid(),:t,:o,:od,:n,:p,:a,:la,:lo,'PLACED',:tk,:d) RETURNING id")
        .param("t", t).param("o", o.outletId()).param("od", o.id()).param("n", in.customerName().trim()).param("p", in.customerPhone().trim()).param("a", in.addressText().trim()).param("la", in.destLat()).param("lo", in.destLng()).param("tk", token).param("d", distance).query(UUID.class).single();
  }
  @Override public void update(UUID t, UUID id, DeliveryIn in, BigDecimal distance) {
    db.sql("UPDATE deliveries SET customer_name=:n, customer_phone=:p, address_text=:a, dest_lat=:la, dest_lng=:lo, distance_km=:d, updated_at=now(), version=version+1 WHERE id=:i AND tenant_id=:t")
        .param("n", in.customerName().trim()).param("p", in.customerPhone().trim()).param("a", in.addressText().trim()).param("la", in.destLat()).param("lo", in.destLng()).param("d", distance).param("i", id).param("t", t).update();
  }
  @Override public void move(UUID id, String from, String to, UUID by, String note, Instant at, UUID rider, boolean assigned, boolean pickedUp, boolean delivered) {
    db.sql("UPDATE deliveries SET status=:to, rider_id=:r, assigned_at=CASE WHEN :as THEN :at ELSE assigned_at END, picked_up_at=CASE WHEN :pu THEN :at ELSE picked_up_at END, delivered_at=CASE WHEN :dl THEN :at ELSE delivered_at END, failed_reason=CASE WHEN :to IN ('FAILED','CANCELLED') THEN :note ELSE failed_reason END, updated_at=:at, version=version+1 WHERE id=:i")
        .param("to", to).param("r", rider).param("as", assigned).param("pu", pickedUp).param("dl", delivered).param("at", Timestamp.from(at)).param("note", note).param("i", id).update();
    history(id, from, to, by, note, at);
  }
  @Override public void history(UUID d, String from, String to, UUID by, String note, Instant at) {
    db.sql("INSERT INTO delivery_status_history(id,delivery_id,from_status,to_status,changed_by,note,changed_at) VALUES (gen_random_uuid(),:d,:f,:to,:by,:n,:at)").param("d", d).param("f", from).param("to", to).param("by", by).param("n", note).param("at", Timestamp.from(at)).update();
  }
  @Override public void setOverride(UUID id, BigDecimal charge, String reason, UUID by) {
    db.sql("UPDATE deliveries SET charge_override=CAST(:c AS numeric), charge_override_reason=CASE WHEN CAST(:c AS numeric) IS NULL THEN NULL ELSE :r END, charge_override_by=CASE WHEN CAST(:c AS numeric) IS NULL THEN NULL ELSE CAST(:by AS uuid) END, updated_at=now(), version=version+1 WHERE id=:i")
        .param("c", charge).param("r", reason).param("by", by).param("i", id).update();
  }
  @Override public boolean chargeBilled(UUID order) { return db.sql("SELECT EXISTS (SELECT 1 FROM bills WHERE order_id=:o AND delivery_charge_total > 0 AND status <> 'VOID')").param("o", order).query(Boolean.class).single(); }
  @Override public Optional<DeliveryView> view(UUID t, UUID id) { return db.sql(VIEW + "WHERE d.id=:i AND d.tenant_id=:t").param("i", id).param("t", t).query(JdbcDeliveryRepository::map).optional(); }
  @Override public List<DeliveryView> list(UUID t, UUID o, boolean active, Instant since) {
    return db.sql(VIEW + "WHERE d.tenant_id=:t AND d.outlet_id=:o AND ((:act AND d.status IN ('PLACED','PREPARING','READY','ASSIGNED','PICKED_UP')) OR (NOT :act AND d.status IN ('DELIVERED','CANCELLED','FAILED') AND d.updated_at >= :since)) ORDER BY d.created_at DESC LIMIT 200")
        .param("t", t).param("o", o).param("act", active).param("since", Timestamp.from(since)).query(JdbcDeliveryRepository::map).list();
  }
  @Override public List<DeliveryEvent> timeline(UUID d) {
    return db.sql("SELECT to_status, changed_at, note FROM delivery_status_history WHERE delivery_id=:d ORDER BY changed_at, id").param("d", d).query((r, n) -> new DeliveryEvent(r.getString(1), ts(r, "changed_at"), r.getString(3))).list();
  }
  @Override public List<RiderJobView> jobs(UUID t, UUID rider) {
    return db.sql("""
        SELECT d.id, o.order_no, d.status, d.customer_name, d.customer_phone, d.address_text, d.dest_lat, d.dest_lng, d.distance_km,
          coalesce((SELECT sum(b.grand_total - b.amount_paid) FROM bills b WHERE b.order_id=d.order_id AND b.status <> 'VOID'),0)
        FROM deliveries d JOIN orders o ON o.id=d.order_id WHERE d.tenant_id=:t AND d.rider_id=:r AND d.status IN ('ASSIGNED','PICKED_UP') ORDER BY d.assigned_at""").param("t", t).param("r", rider)
        .query((r, n) -> new RiderJobView(r.getObject(1, UUID.class), r.getInt(2), r.getString(3), r.getString(4), r.getString(5), r.getString(6), r.getBigDecimal(7), r.getBigDecimal(8), r.getBigDecimal(10).toPlainString(), plain(r.getBigDecimal(9)))).list();
  }
  @Override public Geo outletGeo(UUID t, UUID o) {
    return db.sql("SELECT latitude, longitude, delivery_distance_factor FROM outlets WHERE id=:o AND tenant_id=:t").param("o", o).param("t", t).query((r, n) -> new Geo(r.getBigDecimal(1), r.getBigDecimal(2), r.getBigDecimal(3))).single();
  }
  @Override public int avgSpeedKmph(UUID o) { return db.sql("SELECT coalesce((SELECT avg_speed_kmph FROM outlet_notification_settings WHERE outlet_id=:o), 20)").param("o", o).query(Integer.class).single(); }
  @Override public int arrivingRadiusM(UUID o) { return db.sql("SELECT coalesce((SELECT arriving_radius_m FROM outlet_notification_settings WHERE outlet_id=:o), 150)").param("o", o).query(Integer.class).single(); }

  @Override public Optional<Instant> lastLocationAt(UUID d) { return db.sql("SELECT recorded_at FROM rider_locations WHERE delivery_id=:d ORDER BY recorded_at DESC LIMIT 1").param("d", d).query(Timestamp.class).optional().map(Timestamp::toInstant); }
  @Override public void insertLocation(UUID d, UUID rider, RiderPoint p, Instant now) {
    db.sql("INSERT INTO rider_locations(delivery_id,rider_id,latitude,longitude,accuracy_m,speed_mps,heading_deg,recorded_at,received_at) VALUES (:d,:r,:la,:lo,:ac,:sp,:hd,:rec,:now)")
        .param("d", d).param("r", rider).param("la", p.latitude()).param("lo", p.longitude()).param("ac", p.accuracyM()).param("sp", p.speedMps()).param("hd", p.headingDeg()).param("rec", Timestamp.from(p.recordedAt())).param("now", Timestamp.from(now)).update();
  }
  @Override public void updateTracking(UUID id, Integer eta, boolean arriving) { db.sql("UPDATE deliveries SET eta_minutes=:e, arriving_notified=(arriving_notified OR :a), updated_at=now() WHERE id=:i").param("e", eta).param("a", arriving).param("i", id).update(); }
  @Override public Optional<TrackPoint> latestLocation(UUID d) {
    return db.sql("SELECT latitude, longitude, recorded_at FROM rider_locations WHERE delivery_id=:d ORDER BY recorded_at DESC LIMIT 1").param("d", d).query((r, n) -> new TrackPoint(r.getBigDecimal(1), r.getBigDecimal(2), ts(r, "recorded_at"))).optional();
  }
  @Override public Optional<TrackRow> byToken(String token) {
    return db.sql("""
        SELECT d.id, d.status, d.updated_at, ou.name, ou.phone, r.name, d.dest_lat, d.dest_lng, d.eta_minutes, d.arriving_notified
        FROM deliveries d JOIN outlets ou ON ou.id=d.outlet_id LEFT JOIN riders r ON r.id=d.rider_id WHERE d.tracking_token=:t""").param("t", token)
        .query((r, n) -> new TrackRow(r.getObject(1, UUID.class), r.getString(2), ts(r, "updated_at"), r.getString(4), r.getString(5), r.getString(6), r.getBigDecimal(7), r.getBigDecimal(8), (Integer) r.getObject(9), r.getBoolean(10))).optional();
  }
  @Override public int deleteLocationsBefore(Instant cutoff) { return db.sql("DELETE FROM rider_locations WHERE recorded_at < :c").param("c", Timestamp.from(cutoff)).update(); }

  // ---- rider offers
  @Override public Optional<RiderOfferSettings> offerSettings(UUID t, UUID o) {
    return db.sql("SELECT rider_offers_enabled, rider_offer_seconds FROM outlets WHERE id=:o AND tenant_id=:t").param("o", o).param("t", t).query((r, n) -> new RiderOfferSettings(r.getBoolean(1), r.getInt(2))).optional();
  }
  @Override public void saveOfferSettings(UUID t, UUID o, boolean enabled, int seconds) {
    db.sql("UPDATE outlets SET rider_offers_enabled=:e, rider_offer_seconds=:s, updated_at=now() WHERE id=:o AND tenant_id=:t").param("e", enabled).param("s", seconds).param("o", o).param("t", t).update();
  }
  private static OfferRow offer(java.sql.ResultSet r, int n) throws java.sql.SQLException { return new OfferRow(r.getObject(1, UUID.class), r.getObject(2, UUID.class), r.getObject(3, UUID.class), ts(r, "expires_at")); }
  private static final String OFFER = "SELECT id, delivery_id, rider_id, expires_at FROM delivery_offers WHERE outcome='OFFERED' AND ";
  @Override public Optional<OfferRow> openOfferOf(UUID d) { return db.sql(OFFER + "delivery_id=:d").param("d", d).query(JdbcDeliveryRepository::offer).optional(); }
  @Override public Optional<OfferRow> openOfferFor(UUID d, UUID rider) { return db.sql(OFFER + "delivery_id=:d AND rider_id=:r").param("d", d).param("r", rider).query(JdbcDeliveryRepository::offer).optional(); }
  @Override public Optional<UUID> nextRiderToOffer(UUID t, UUID o, UUID d) {
    return db.sql("""
        SELECT r.id FROM riders r
        WHERE r.tenant_id=:t AND r.outlet_id=:o AND r.active AND r.status='AVAILABLE' AND r.user_id IS NOT NULL AND r.rider_type='OWN'
          AND NOT EXISTS (SELECT 1 FROM delivery_offers f WHERE f.delivery_id=:d AND f.rider_id=r.id)
          AND NOT EXISTS (SELECT 1 FROM delivery_offers f WHERE f.rider_id=r.id AND f.outcome='OFFERED')
        ORDER BY coalesce((SELECT max(x.assigned_at) FROM deliveries x WHERE x.rider_id=r.id), TIMESTAMPTZ 'epoch'), r.name LIMIT 1""")
        .param("t", t).param("o", o).param("d", d).query(UUID.class).optional();
  }
  @Override public void insertOffer(UUID t, UUID o, UUID d, UUID rider, Instant now, Instant expires) {
    db.sql("INSERT INTO delivery_offers(id,tenant_id,outlet_id,delivery_id,rider_id,offered_at,expires_at) VALUES (gen_random_uuid(),:t,:o,:d,:r,:now,:ex)")
        .param("t", t).param("o", o).param("d", d).param("r", rider).param("now", Timestamp.from(now)).param("ex", Timestamp.from(expires)).update();
  }
  @Override public void closeOffer(UUID id, String outcome, Instant at) { db.sql("UPDATE delivery_offers SET outcome=:oc, answered_at=:at WHERE id=:i AND outcome='OFFERED'").param("oc", outcome).param("at", Timestamp.from(at)).param("i", id).update(); }
  @Override public int closeOpenOffers(UUID d, String outcome, Instant at) { return db.sql("UPDATE delivery_offers SET outcome=:oc, answered_at=:at WHERE delivery_id=:d AND outcome='OFFERED'").param("oc", outcome).param("at", Timestamp.from(at)).param("d", d).update(); }
  @Override public List<ExpiredOffer> expiredOffers(Instant now, int limit) {
    return db.sql("SELECT tenant_id, delivery_id FROM delivery_offers WHERE outcome='OFFERED' AND expires_at <= :now ORDER BY expires_at LIMIT :l").param("now", Timestamp.from(now)).param("l", limit)
        .query((r, n) -> new ExpiredOffer(r.getObject(1, UUID.class), r.getObject(2, UUID.class))).list();
  }
  @Override public List<RiderOfferView> offersOfRider(UUID t, UUID rider, Instant now) {
    return db.sql("""
        SELECT d.id, o.order_no, d.customer_name, d.address_text, d.distance_km, f.expires_at,
          coalesce((SELECT sum(b.grand_total - b.amount_paid) FROM bills b WHERE b.order_id=d.order_id AND b.status <> 'VOID'),0)
        FROM delivery_offers f JOIN deliveries d ON d.id=f.delivery_id JOIN orders o ON o.id=d.order_id
        WHERE f.tenant_id=:t AND f.rider_id=:r AND f.outcome='OFFERED' AND f.expires_at > :now AND d.status='READY'
          AND EXISTS (SELECT 1 FROM riders rr WHERE rr.id=f.rider_id AND rr.active AND rr.status='AVAILABLE') ORDER BY f.offered_at""").param("t", t).param("r", rider).param("now", Timestamp.from(now))
        .query((r, n) -> { var ex = ts(r, "expires_at"); return new RiderOfferView(r.getObject(1, UUID.class), r.getInt(2), r.getString(3), r.getString(4), plain(r.getBigDecimal(5)), r.getBigDecimal(7).toPlainString(), ex, (int) Math.max(0, java.time.Duration.between(now, ex).getSeconds())); }).list();
  }
  @Override public List<OpenOfferView> openOffers(UUID t, UUID o) {
    return db.sql("SELECT f.delivery_id, f.rider_id, r.name, f.expires_at FROM delivery_offers f JOIN riders r ON r.id=f.rider_id WHERE f.tenant_id=:t AND f.outlet_id=:o AND f.outcome='OFFERED'").param("t", t).param("o", o)
        .query((r, n) -> new OpenOfferView(r.getObject(1, UUID.class), r.getObject(2, UUID.class), r.getString(3), ts(r, "expires_at"))).list();
  }
  @Override public Instant dayStart(UUID o, Instant now) {
    var z = db.sql("SELECT timezone, day_start_hour FROM outlets WHERE id=:o").param("o", o).query((r, n) -> new Object[] {r.getString(1), r.getInt(2)}).optional().orElse(new Object[] {"Asia/Kolkata", 4});
    var zone = java.time.ZoneId.of((String) z[0]); int hour = (Integer) z[1];
    return app.galla.common.BusinessDate.of(now, zone, hour).atStartOfDay(zone).plusHours(hour).toInstant();
  }
  @Override public RiderSummary summary(UUID t, RiderRow rider, Instant from) {
    var f = Timestamp.from(from);
    var c = db.sql("""
        SELECT count(*) FILTER (WHERE status='DELIVERED' AND delivered_at >= :f), count(*) FILTER (WHERE status='FAILED' AND updated_at >= :f),
          count(*) FILTER (WHERE status IN ('ASSIGNED','PICKED_UP')), count(*) FILTER (WHERE status='DELIVERED'),
          avg(extract(epoch FROM (delivered_at - picked_up_at)) / 60) FILTER (WHERE status='DELIVERED' AND delivered_at >= :f AND picked_up_at IS NOT NULL)
        FROM deliveries WHERE tenant_id=:t AND rider_id=:r""").param("f", f).param("t", t).param("r", rider.id())
        .query((r, n) -> new Object[] {r.getInt(1), r.getInt(2), r.getInt(3), r.getInt(4), r.getBigDecimal(5)}).single();
    var g = db.sql("""
        SELECT avg(f.rating), count(*) FROM customer_feedback f JOIN bills b ON b.id=f.bill_id JOIN deliveries d ON d.order_id=b.order_id
        WHERE d.tenant_id=:t AND d.rider_id=:r AND d.status='DELIVERED'""").param("t", t).param("r", rider.id()).query((r, n) -> new Object[] {r.getBigDecimal(1), r.getInt(2)}).single();
    var avg = (BigDecimal) c[4]; var rating = (BigDecimal) g[0];
    return new RiderSummary(rider.name(), rider.status(), (Integer) c[0], (Integer) c[1], (Integer) c[2], (Integer) c[3], avg == null ? null : avg.setScale(0, java.math.RoundingMode.HALF_UP).toPlainString(),
        rating == null ? null : rating.setScale(1, java.math.RoundingMode.HALF_UP).toPlainString(), (Integer) g[1]);
  }
}
