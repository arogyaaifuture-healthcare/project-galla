package app.galla.delivery;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.delivery.DeliveryDtos.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultDeliveryService implements DeliveryService {
  private static final Map<String, Set<String>> NEXT = Map.of("PLACED", Set.of("PREPARING", "CANCELLED"), "PREPARING", Set.of("READY", "CANCELLED"), "READY", Set.of("CANCELLED"),
      "ASSIGNED", Set.of("PICKED_UP", "READY", "CANCELLED"), "PICKED_UP", Set.of("DELIVERED", "FAILED"));
  private static final Set<String> RIDER_MOVES = Set.of("PICKED_UP", "DELIVERED", "FAILED"), TERMINAL = Set.of("DELIVERED", "CANCELLED", "FAILED");
  private static final SecureRandom RANDOM = new SecureRandom();
  private final DeliveryRepository repo; private final AuditLog audit; private final Clock clock;
  private final Map<UUID, Instant> lastCall = new ConcurrentHashMap<>();
  DefaultDeliveryService(DeliveryRepository repo, AuditLog audit, Clock clock) { this.repo = repo; this.audit = audit; this.clock = clock; }
  private static ApiException bad(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }
  private static BigDecimal dec(String s) { return s == null || s.isBlank() ? null : new BigDecimal(s); }

  // ---- settings
  @Override @Transactional(readOnly = true) public DeliverySettingsView settings(UUID t, UUID o) { return repo.settings(t, o).orElseThrow(() -> ApiException.notFound("Outlet")); }
  @Override @Transactional public DeliverySettingsView saveSettings(UUID t, UUID u, UUID o, DeliverySettingsIn in) {
    settings(t, o);
    if ((in.latitude() == null) != (in.longitude() == null)) throw bad("LOCATION_INCOMPLETE", "Set both the latitude and the longitude of the outlet, or neither");
    if ("DISTANCE_SLABS".equals(in.mode()) && in.latitude() == null) throw bad("OUTLET_LOCATION_REQUIRED", "Set the outlet's location first: distance charges need it");
    if (in.maxRadiusKm() != null && in.latitude() == null) throw bad("OUTLET_LOCATION_REQUIRED", "Set the outlet's location first: a delivery radius needs it");
    var factor = new BigDecimal(in.distanceFactor());
    if (factor.compareTo(BigDecimal.ONE) < 0 || factor.compareTo(BigDecimal.valueOf(3)) > 0) throw bad("FACTOR_INVALID", "The distance factor must be between 1.00 and 3.00");
    if (in.taxProfileId() != null && !repo.taxProfileOk(t, in.taxProfileId())) throw bad("TAX_PROFILE_INVALID", "Choose one of your tax profiles");
    if (in.freeAbove() != null && !in.freeAbove().isBlank() && new BigDecimal(in.freeAbove()).signum() == 0) throw bad("FREE_ABOVE_INVALID", "Free delivery above must be more than zero, or empty");
    if (in.maxRadiusKm() != null && !in.maxRadiusKm().isBlank() && new BigDecimal(in.maxRadiusKm()).signum() == 0) throw bad("RADIUS_INVALID", "The delivery radius must be more than zero, or empty");
    repo.saveSettings(t, o, in);
    audit.record(AuditEvent.tenantUser(t, u, "DELIVERY_SETTINGS_SAVED", "outlet", o, Map.of("mode", in.mode(), "flat", String.valueOf(in.flatCharge()), "freeAbove", String.valueOf(in.freeAbove()), "maxRadiusKm", String.valueOf(in.maxRadiusKm()), "factor", in.distanceFactor())));
    return settings(t, o);
  }
  @Override @Transactional(readOnly = true) public List<DeliverySlabView> slabs(UUID t, UUID o) { settings(t, o); return repo.slabs(o); }
  @Override @Transactional public List<DeliverySlabView> saveSlabs(UUID t, UUID u, UUID o, DeliverySlabsIn in) {
    settings(t, o);
    var sorted = in.slabs().stream().sorted(Comparator.comparing(s -> new BigDecimal(s.fromKm()))).toList();
    BigDecimal prevTo = null;
    for (var s : sorted) {
      var from = new BigDecimal(s.fromKm()); var to = new BigDecimal(s.toKm());
      if (to.compareTo(from) <= 0) throw bad("SLAB_INVALID", "Each band must end after it starts (" + s.fromKm() + " to " + s.toKm() + " km)");
      if (prevTo != null && from.compareTo(prevTo) < 0) throw bad("SLABS_OVERLAP", "Distance bands must not overlap (around " + s.fromKm() + " km)");
      prevTo = to;
    }
    repo.replaceSlabs(t, o, sorted);
    audit.record(AuditEvent.tenantUser(t, u, "DELIVERY_SLABS_SAVED", "outlet", o, Map.of("bands", sorted.size())));
    return repo.slabs(o);
  }
  @Override @Transactional(readOnly = true) public DeliveryQuoteOut quote(UUID t, DeliveryQuoteIn in) {
    if (in.outletId() == null) throw bad("OUTLET_REQUIRED", "Choose an outlet");
    var s = settings(t, in.outletId()); var geo = repo.outletGeo(t, in.outletId());
    BigDecimal km = geo.latitude() == null ? null : DeliveryCharge.distanceKm(geo.latitude().doubleValue(), geo.longitude().doubleValue(), in.destLat().doubleValue(), in.destLng().doubleValue(), geo.factor());
    var slabs = repo.slabs(in.outletId()).stream().map(x -> new DeliveryCharge.Slab(new BigDecimal(x.fromKm()), new BigDecimal(x.toKm()), new BigDecimal(x.charge()))).toList();
    var q = DeliveryCharge.quote(DefaultDeliveryCharges.rules(s), slabs, km, dec(in.subtotalAfterDiscount()) == null ? BigDecimal.ZERO : dec(in.subtotalAfterDiscount()), null);
    return new DeliveryQuoteOut(q.distanceKm() == null ? null : q.distanceKm().toPlainString(), q.charge().toPlainString(), q.reason());
  }

  // ---- riders
  @Override @Transactional(readOnly = true) public List<RiderView> riders(UUID t, UUID o) { settings(t, o); return repo.riders(t, o); }
  private void checkRider(UUID t, RiderIn in) {
    if (!repo.outletExists(t, in.outletId())) throw ApiException.notFound("Outlet");
    if ("PARTNER".equals(in.riderType())) {
      if (in.partnerName() == null || in.partnerName().isBlank()) throw bad("PARTNER_NAME_REQUIRED", "Enter the partner's name");
      if (in.userId() != null) throw bad("PARTNER_NO_LOGIN", "A partner rider does not sign in; staff move the delivery along");
    } else if (in.userId() != null && !repo.riderUserOk(t, in.userId())) throw bad("RIDER_USER_INVALID", "Pick a staff login with the Rider role");
    if (in.phone().replaceAll("[\\s\\-()+]", "").length() < 7) throw bad("BAD_PHONE", "Phone number looks wrong");
  }
  @Override @Transactional public RiderView createRider(UUID t, UUID u, RiderIn in) {
    checkRider(t, in);
    var id = repo.insertRider(t, in);
    audit.record(AuditEvent.tenantUser(t, u, "RIDER_CREATED", "rider", id, Map.of("name", in.name(), "type", in.riderType())));
    return repo.rider(t, id).orElseThrow();
  }
  @Override @Transactional public RiderView updateRider(UUID t, UUID u, UUID id, RiderIn in) {
    var cur = repo.lockRider(t, id).orElseThrow(() -> ApiException.notFound("Rider"));
    checkRider(t, in);
    if (!cur.outletId().equals(in.outletId())) throw bad("OUTLET_FIXED", "A rider cannot move to another outlet");
    if ("BUSY".equals(cur.status()) && (Boolean.FALSE.equals(in.active()) || in.status() != null)) throw ApiException.conflict("RIDER_BUSY", "This rider is on a delivery. Finish or unassign it first.");
    repo.updateRider(t, id, in);
    audit.record(AuditEvent.tenantUser(t, u, "RIDER_UPDATED", "rider", id, Map.of("name", in.name(), "active", String.valueOf(in.active()))));
    return repo.rider(t, id).orElseThrow();
  }

  // ---- deliveries
  private DeliveryView full(UUID t, UUID id) {
    var v = repo.view(t, id).orElseThrow(() -> ApiException.notFound("Delivery"));
    return new DeliveryView(v.id(), v.orderId(), v.orderNo(), v.status(), v.customerName(), v.customerPhone(), v.addressText(), v.destLat(), v.destLng(), v.distanceKm(), v.chargeOverride(), v.riderId(), v.riderName(), v.riderType(), v.etaMinutes(), v.trackingToken(), v.partnerOrder(), v.partnerName(), v.externalRef(), v.createdAt(), repo.timeline(id));
  }
  @Override @Transactional public DeliveryView saveForOrder(UUID t, UUID u, UUID orderId, DeliveryIn in) {
    var o = repo.order(t, orderId).orElseThrow(() -> ApiException.notFound("Order"));
    if (!"DELIVERY".equals(o.type())) throw bad("NOT_A_DELIVERY_ORDER", "Only a delivery order can have a delivery address");
    if (!"OPEN".equals(o.status()) && !"BILLED".equals(o.status())) throw ApiException.conflict("ORDER_NOT_EDITABLE", "This order is already paid or cancelled");
    if ((in.destLat() == null) != (in.destLng() == null)) throw bad("LOCATION_INCOMPLETE", "Give both the latitude and the longitude of the address, or neither");
    var geo = repo.outletGeo(t, o.outletId());
    BigDecimal km = in.destLat() == null || geo.latitude() == null ? null : DeliveryCharge.distanceKm(geo.latitude().doubleValue(), geo.longitude().doubleValue(), in.destLat().doubleValue(), in.destLng().doubleValue(), geo.factor());
    var cur = repo.forOrder(t, orderId).orElse(null);
    UUID id;
    if (cur == null) {
      var tokenBytes = new byte[32]; RANDOM.nextBytes(tokenBytes);
      id = repo.insert(t, o, in, km, Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes));
      repo.history(id, null, "PLACED", u, null, clock.instant());
      audit.record(AuditEvent.tenantUser(t, u, "DELIVERY_CREATED", "delivery", id, Map.of("orderNo", o.orderNo(), "distanceKm", String.valueOf(km))));
    } else {
      id = cur.id();
      if (!Set.of("PLACED", "PREPARING", "READY").contains(cur.status())) throw ApiException.conflict("DELIVERY_LOCKED", "The delivery is already on its way or finished, so the address cannot change");
      if (repo.chargeBilled(orderId)) throw ApiException.conflict("CHARGE_ALREADY_BILLED", "The delivery charge is already on a bill. Void that bill to change the address.");
      repo.update(t, id, in, km);
      audit.record(AuditEvent.tenantUser(t, u, "DELIVERY_UPDATED", "delivery", id, Map.of("orderNo", o.orderNo(), "distanceKm", String.valueOf(km))));
    }
    return full(t, id);
  }
  @Override @Transactional(readOnly = true) public DeliveryView forOrder(UUID t, UUID order) { return repo.forOrder(t, order).map(r -> full(t, r.id())).orElse(null); }
  @Override @Transactional(readOnly = true) public List<DeliveryView> list(UUID t, UUID o, boolean active) { settings(t, o); return repo.list(t, o, active, clock.instant().minus(Duration.ofHours(24))); }
  @Override @Transactional(readOnly = true) public DeliveryView get(UUID t, UUID id) { return full(t, id); }
  @Override @Transactional(readOnly = true) public RiderPlace riderPlace(UUID t, UUID id) {
    var d = full(t, id);
    boolean login = d.riderId() != null && repo.rider(t, d.riderId()).map(r -> r.userId() != null).orElse(false);
    return new RiderPlace(repo.latestLocation(d.id()).orElse(null), d.riderName(), login);
  }

  @Override @Transactional public DeliveryView assign(UUID t, UUID u, UUID id, UUID riderId) {
    var d = repo.lock(t, id).orElseThrow(() -> ApiException.notFound("Delivery"));
    if (!"READY".equals(d.status())) throw ApiException.conflict("ILLEGAL_TRANSITION", "A rider can be assigned only when the order is ready");
    var r = repo.lockRider(t, riderId).orElseThrow(() -> ApiException.notFound("Rider"));
    if (!r.outletId().equals(d.outletId())) throw bad("RIDER_OTHER_OUTLET", "This rider belongs to another outlet");
    if (!r.active() || !"AVAILABLE".equals(r.status())) throw ApiException.conflict("RIDER_NOT_AVAILABLE", r.name() + " is not available right now");
    repo.setRiderStatus(riderId, "BUSY");
    var now = clock.instant();
    repo.closeOpenOffers(id, "CANCELLED", now);   // someone on the desk chose: stop asking the rider
    repo.move(id, "READY", "ASSIGNED", u, null, now, riderId, true, false, false);
    audit.record(AuditEvent.tenantUser(t, u, "DELIVERY_ASSIGNED", "delivery", id, Map.of("rider", r.name())));
    return full(t, id);
  }

  private DeliveryView move(UUID t, UUID user, boolean rider, UUID id, String to, String note) {
    var d = repo.lock(t, id).orElseThrow(() -> ApiException.notFound("Delivery"));
    if (rider) {
      var me = repo.riderOfUser(t, user).orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "NOT_A_RIDER", "This login is not linked to a rider"));
      if (!me.id().equals(d.riderId()) || !RIDER_MOVES.contains(to)) throw new ApiException(HttpStatus.FORBIDDEN, "NOT_YOUR_DELIVERY", "This delivery is not assigned to you");
    }
    if (!NEXT.getOrDefault(d.status(), Set.of()).contains(to)) throw ApiException.conflict("ILLEGAL_TRANSITION", "A delivery cannot go from " + d.status() + " to " + to);
    var why = note == null || note.isBlank() ? null : note.trim();
    if (("FAILED".equals(to) || "CANCELLED".equals(to)) && why == null) throw bad("NOTE_REQUIRED", "Say why");
    boolean unassign = "ASSIGNED".equals(d.status()) && "READY".equals(to);
    var riderAfter = unassign ? null : d.riderId();
    repo.move(id, d.status(), to, user, why, clock.instant(), riderAfter, false, "PICKED_UP".equals(to), "DELIVERED".equals(to));
    var at = clock.instant();
    if ("READY".equals(to)) offerNext(t, d.outletId(), id); else repo.closeOpenOffers(id, "CANCELLED", at);
    if (d.riderId() != null && (unassign || TERMINAL.contains(to))) repo.lockRider(t, d.riderId()).filter(r -> "BUSY".equals(r.status())).ifPresent(r -> repo.setRiderStatus(r.id(), "AVAILABLE"));
    audit.record(AuditEvent.tenantUser(t, user, "DELIVERY_" + to, "delivery", id, Map.of("from", d.status(), "note", why == null ? "" : why)));
    return full(t, id);
  }
  @Override @Transactional public DeliveryView status(UUID t, UUID u, UUID id, String to, String note) { return move(t, u, false, id, to, note); }
  @Override @Transactional public DeliveryView riderStatus(UUID t, UUID u, UUID id, String to, String note) { return move(t, u, true, id, to, note); }

  @Override @Transactional public DeliveryView overrideCharge(UUID t, UUID u, UUID id, DeliveryOverrideIn in) {
    var d = repo.lock(t, id).orElseThrow(() -> ApiException.notFound("Delivery"));
    if (repo.chargeBilled(d.orderId())) throw ApiException.conflict("CHARGE_ALREADY_BILLED", "The delivery charge is already on a bill. Void that bill to change it.");
    var charge = dec(in.charge());
    repo.setOverride(id, charge, in.reason().trim(), u);
    audit.record(AuditEvent.tenantUser(t, u, "DELIVERY_CHARGE_OVERRIDDEN", "delivery", id, Map.of("charge", charge == null ? "cleared" : charge.toPlainString(), "reason", in.reason().trim())));
    return full(t, id);
  }

  // ---- rider side
  @Override @Transactional(readOnly = true) public List<RiderJobView> jobs(UUID t, UUID user) {
    return repo.riderOfUser(t, user).map(r -> repo.jobs(t, r.id())).orElse(List.of());
  }
  @Override @Transactional public RiderLocationOut location(UUID t, UUID user, RiderLocationIn in) {
    var me = repo.riderOfUser(t, user).orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "NOT_A_RIDER", "This login is not linked to a rider"));
    var now = clock.instant();
    var before = lastCall.put(in.deliveryId(), now);
    if (before != null && Duration.between(before, now).compareTo(Duration.ofSeconds(3)) < 0) throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_FREQUENT", "Locations are accepted once every 3 seconds");
    var d = repo.lock(t, in.deliveryId()).orElseThrow(() -> ApiException.notFound("Delivery"));
    if (!me.id().equals(d.riderId()) || !Set.of("ASSIGNED", "PICKED_UP").contains(d.status())) throw new ApiException(HttpStatus.FORBIDDEN, "NOT_YOUR_DELIVERY", "This delivery is not assigned to you");
    Instant last = repo.lastLocationAt(d.id()).orElse(null); int saved = 0, dropped = 0; RiderPoint newest = null;
    for (var p : in.points().stream().sorted(Comparator.comparing(RiderPoint::recordedAt)).toList()) {
      boolean ok = (p.accuracyM() == null || p.accuracyM().compareTo(BigDecimal.valueOf(200)) <= 0) && !p.recordedAt().isBefore(now.minusSeconds(120)) && !p.recordedAt().isAfter(now.plusSeconds(30))
          && (last == null || Duration.between(last, p.recordedAt()).compareTo(Duration.ofSeconds(5)) >= 0);
      if (!ok) { dropped++; continue; }
      repo.insertLocation(d.id(), me.id(), p, now); last = p.recordedAt(); newest = p; saved++;
    }
    if (newest != null && "PICKED_UP".equals(d.status()) && d.destLat() != null) {
      double km = DeliveryCharge.haversineKm(newest.latitude().doubleValue(), newest.longitude().doubleValue(), d.destLat().doubleValue(), d.destLng().doubleValue());
      boolean near = km * 1000 <= repo.arrivingRadiusM(d.outletId());
      if (near || Duration.between(d.updatedAt(), now).compareTo(Duration.ofSeconds(30)) >= 0) {
        int speed = Math.max(1, repo.avgSpeedKmph(d.outletId()));
        repo.updateTracking(d.id(), BigDecimal.valueOf(km / speed * 60).setScale(0, RoundingMode.CEILING).intValue(), near);
      }
    }
    return new RiderLocationOut(saved, dropped);
  }

  // ---- the customer's link
  @Override @Transactional(readOnly = true) public TrackView track(String token) {
    var r = repo.byToken(token).orElseThrow(() -> ApiException.notFound("Delivery"));
    boolean done = TERMINAL.contains(r.status());
    if (done && Duration.between(r.updatedAt(), clock.instant()).compareTo(Duration.ofHours(2)) > 0) throw new ApiException(HttpStatus.GONE, "TRACKING_EXPIRED", "This tracking link has expired");
    var timeline = repo.timeline(r.id()).stream().map(e -> new DeliveryEvent(e.status(), e.at(), null)).toList();   // staff notes stay private
    boolean showRider = Set.of("ASSIGNED", "PICKED_UP", "DELIVERED").contains(r.status()) && r.riderName() != null;
    var point = "PICKED_UP".equals(r.status()) ? repo.latestLocation(r.id()).orElse(null) : null;
    return new TrackView(r.status(), timeline, r.outletName(), r.outletPhone(), showRider ? r.riderName().trim().split("\\s+")[0] : null, r.destLat(), r.destLng(), point, "PICKED_UP".equals(r.status()) ? r.eta() : null, "PICKED_UP".equals(r.status()) && r.arriving());
  }

  // ---- rider offers
  /** Ask the next free rider (when the outlet has offers on). The caller holds the delivery's row lock, so two offers can never be made at once. */
  private void offerNext(UUID t, UUID outlet, UUID delivery) {
    var s = repo.offerSettings(t, outlet).orElse(null);
    if (s == null || !s.enabled()) return;
    repo.nextRiderToOffer(t, outlet, delivery).ifPresent(rider -> {
      var now = clock.instant();
      repo.insertOffer(t, outlet, delivery, rider, now, now.plusSeconds(s.seconds()));
      audit.record(AuditEvent.system(t, "DELIVERY_OFFERED", "delivery", delivery, Map.of("rider", rider.toString())));
    });
  }
  @Override @Transactional(readOnly = true) public RiderOfferSettings offerSettings(UUID t, UUID o) { return repo.offerSettings(t, o).orElseThrow(() -> ApiException.notFound("Outlet")); }
  @Override @Transactional public RiderOfferSettings saveOfferSettings(UUID t, UUID u, UUID o, RiderOfferSettingsIn in) {
    offerSettings(t, o);
    repo.saveOfferSettings(t, o, in.enabled(), in.seconds());
    if (!in.enabled()) repo.openOffers(t, o).forEach(x -> repo.closeOpenOffers(x.deliveryId(), "CANCELLED", clock.instant()));
    audit.record(AuditEvent.tenantUser(t, u, "RIDER_OFFERS_SAVED", "outlet", o, Map.of("enabled", String.valueOf(in.enabled()), "seconds", String.valueOf(in.seconds()))));
    return offerSettings(t, o);
  }
  @Override @Transactional(readOnly = true) public List<OpenOfferView> openOffers(UUID t, UUID o) { offerSettings(t, o); return repo.openOffers(t, o); }
  @Override @Transactional(readOnly = true) public List<RiderOfferView> riderOffers(UUID t, UUID user) {
    return repo.riderOfUser(t, user).map(r -> repo.offersOfRider(t, r.id(), clock.instant())).orElse(List.of());
  }
  private DeliveryRepository.RiderRow me(UUID t, UUID user) { return repo.riderOfUser(t, user).orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "NOT_A_RIDER", "This login is not linked to a rider")); }
  @Override @Transactional public DeliveryView acceptOffer(UUID t, UUID user, UUID id) {
    var me = me(t, user);
    var d = repo.lock(t, id).orElseThrow(() -> ApiException.notFound("Delivery"));
    var offer = repo.openOfferFor(id, me.id()).orElseThrow(() -> ApiException.conflict("OFFER_GONE", "This delivery is no longer offered to you"));
    var now = clock.instant();
    if (!offer.expiresAt().isAfter(now)) throw ApiException.conflict("OFFER_EXPIRED", "The time ran out, so this delivery went to another rider");
    if (!"READY".equals(d.status())) throw ApiException.conflict("ILLEGAL_TRANSITION", "This delivery is no longer waiting for a rider");
    var r = repo.lockRider(t, me.id()).orElseThrow(() -> ApiException.notFound("Rider"));
    if (!r.active() || !"AVAILABLE".equals(r.status())) throw ApiException.conflict("RIDER_NOT_AVAILABLE", "You are not available right now");
    repo.setRiderStatus(r.id(), "BUSY");
    repo.closeOffer(offer.id(), "ACCEPTED", now);
    repo.move(id, "READY", "ASSIGNED", user, null, now, r.id(), true, false, false);
    audit.record(AuditEvent.tenantUser(t, user, "DELIVERY_OFFER_ACCEPTED", "delivery", id, Map.of("rider", r.name())));
    return full(t, id);
  }
  @Override @Transactional public OfferAnswerOut declineOffer(UUID t, UUID user, UUID id) {
    var me = me(t, user);
    var d = repo.lock(t, id).orElseThrow(() -> ApiException.notFound("Delivery"));
    var offer = repo.openOfferFor(id, me.id()).orElseThrow(() -> ApiException.conflict("OFFER_GONE", "This delivery is no longer offered to you"));
    repo.closeOffer(offer.id(), "DECLINED", clock.instant());
    audit.record(AuditEvent.tenantUser(t, user, "DELIVERY_OFFER_DECLINED", "delivery", id, Map.of("rider", me.name())));
    if ("READY".equals(d.status())) offerNext(t, d.outletId(), id);
    return new OfferAnswerOut(true);
  }
  @Override @Transactional public void expireOffer(UUID t, UUID id) {
    var d = repo.lock(t, id).orElse(null);
    if (d == null) return;
    var now = clock.instant();
    var offer = repo.openOfferOf(id).filter(o -> !o.expiresAt().isAfter(now)).orElse(null);
    if (offer == null) return;            // answered or replaced while we waited for the lock
    repo.closeOffer(offer.id(), "EXPIRED", now);
    if ("READY".equals(d.status())) offerNext(t, d.outletId(), id);
  }
  @Override @Transactional(readOnly = true) public List<DeliveryRepository.ExpiredOffer> dueOffers(int limit) { return repo.expiredOffers(clock.instant(), limit); }
  @Override @Transactional(readOnly = true) public RiderSummary riderSummary(UUID t, UUID user) {
    var me = me(t, user);
    return repo.summary(t, me, repo.dayStart(me.outletId(), clock.instant()));
  }
}
