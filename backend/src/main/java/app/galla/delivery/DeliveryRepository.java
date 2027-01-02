package app.galla.delivery;

import app.galla.delivery.DeliveryDtos.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Storage port for delivery settings, riders, deliveries, rider locations and the public tracking read. */
public interface DeliveryRepository {
  record OrderFacts(UUID id, UUID outletId, int orderNo, String type, String status, String source) {}
  record Row(UUID id, UUID outletId, UUID orderId, String status, UUID riderId, BigDecimal destLat, BigDecimal destLng, BigDecimal distanceKm, BigDecimal chargeOverride, Instant updatedAt, boolean arriving) {}
  record RiderRow(UUID id, UUID outletId, String name, String type, UUID userId, boolean active, String status) {}
  record Geo(BigDecimal latitude, BigDecimal longitude, BigDecimal factor) {}

  Optional<OrderFacts> order(UUID tenant, UUID orderId);
  boolean outletExists(UUID tenant, UUID outlet);
  Optional<DeliverySettingsView> settings(UUID tenant, UUID outlet);
  boolean taxProfileOk(UUID tenant, UUID profile);
  void saveSettings(UUID tenant, UUID outlet, DeliverySettingsIn in);
  List<DeliverySlabView> slabs(UUID outlet);
  void replaceSlabs(UUID tenant, UUID outlet, List<DeliverySlabIn> slabs);

  boolean riderUserOk(UUID tenant, UUID user);
  UUID insertRider(UUID tenant, RiderIn in);
  void updateRider(UUID tenant, UUID id, RiderIn in);
  Optional<RiderView> rider(UUID tenant, UUID id);
  Optional<RiderRow> lockRider(UUID tenant, UUID id);
  Optional<RiderRow> riderOfUser(UUID tenant, UUID user);
  List<RiderView> riders(UUID tenant, UUID outlet);
  void setRiderStatus(UUID id, String status);

  Optional<Row> forOrder(UUID tenant, UUID orderId);
  Optional<Row> lock(UUID tenant, UUID id);
  UUID insert(UUID tenant, OrderFacts o, DeliveryIn in, BigDecimal distance, String token);
  void update(UUID tenant, UUID id, DeliveryIn in, BigDecimal distance);
  void move(UUID id, String from, String to, UUID by, String note, Instant at, UUID rider, boolean assigned, boolean pickedUp, boolean delivered);
  void history(UUID delivery, String from, String to, UUID by, String note, Instant at);
  void setOverride(UUID id, BigDecimal charge, String reason, UUID by);
  boolean chargeBilled(UUID order);
  Optional<DeliveryView> view(UUID tenant, UUID id);
  List<DeliveryView> list(UUID tenant, UUID outlet, boolean active, Instant recentSince);
  List<DeliveryEvent> timeline(UUID delivery);
  List<RiderJobView> jobs(UUID tenant, UUID rider);
  Geo outletGeo(UUID tenant, UUID outlet);
  int avgSpeedKmph(UUID outlet);
  int arrivingRadiusM(UUID outlet);

  Optional<Instant> lastLocationAt(UUID delivery);
  void insertLocation(UUID delivery, UUID rider, RiderPoint p, Instant now);
  void updateTracking(UUID id, Integer etaMinutes, boolean arriving);
  Optional<TrackPoint> latestLocation(UUID delivery);
  Optional<TrackRow> byToken(String token);
  record TrackRow(UUID id, String status, Instant updatedAt, String outletName, String outletPhone, String riderName, BigDecimal destLat, BigDecimal destLng, Integer eta, boolean arriving) {}
  int deleteLocationsBefore(Instant cutoff);

  // ---- rider offers
  record OfferRow(UUID id, UUID deliveryId, UUID riderId, Instant expiresAt) {}
  record ExpiredOffer(UUID tenantId, UUID deliveryId) {}
  Optional<RiderOfferSettings> offerSettings(UUID tenant, UUID outlet);
  void saveOfferSettings(UUID tenant, UUID outlet, boolean enabled, int seconds);
  Optional<OfferRow> openOfferOf(UUID delivery);
  Optional<OfferRow> openOfferFor(UUID delivery, UUID rider);
  /** The free rider who has waited longest for a job and has not yet been asked about this delivery; empty when nobody fits. */
  Optional<UUID> nextRiderToOffer(UUID tenant, UUID outlet, UUID delivery);
  void insertOffer(UUID tenant, UUID outlet, UUID delivery, UUID rider, Instant now, Instant expires);
  void closeOffer(UUID offer, String outcome, Instant at);
  int closeOpenOffers(UUID delivery, String outcome, Instant at);
  List<ExpiredOffer> expiredOffers(Instant now, int limit);
  List<RiderOfferView> offersOfRider(UUID tenant, UUID rider, Instant now);
  List<OpenOfferView> openOffers(UUID tenant, UUID outlet);
  Instant dayStart(UUID outlet, Instant now);
  RiderSummary summary(UUID tenant, RiderRow rider, Instant dayStart);
}
