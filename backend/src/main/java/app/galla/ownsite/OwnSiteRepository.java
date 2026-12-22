package app.galla.ownsite;

import app.galla.guestorder.GuestOrderDtos.LineIn;
import app.galla.ownsite.OwnSiteDtos.OwnPageView;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Storage port for the own ordering link. */
interface OwnSiteRepository {
  record Ctx(UUID tenantId, UUID outletId, String outletName, String restaurant, String timezone, OwnPageView page) {}
  /** Where an accepted order is in the kitchen and delivery; delivery is null for takeaway. */
  record Progress(String orderStatus, int active, int preparing, int ready, int served, String delivery) {}
  Progress progress(UUID orderId);
  record Row(UUID id, UUID tenantId, UUID outletId, String status, String type, String name, String phone, String address, String note, List<LineIn> lines, BigDecimal estimate, Instant createdAt, UUID orderId) {}

  Optional<Ctx> bySlug(String slug);
  /** The oldest active owner login of the restaurant: the one an automatic acceptance is recorded under. */
  Optional<UUID> ownerUser(UUID tenant);
  Optional<OwnPageView> page(UUID tenant, UUID outlet);
  String restaurantName(UUID tenant, UUID outlet);
  boolean slugTaken(String slug, UUID exceptOutlet);
  void savePage(UUID tenant, UUID outlet, UUID user, OwnPageView page);
  int pendingCount(UUID outlet);
  Optional<UUID> byKey(UUID outlet, String key);
  UUID insert(UUID tenant, UUID outlet, String type, String name, String phone, String address, String note, List<LineIn> lines, BigDecimal estimate, String key);
  Optional<Row> get(UUID id);
  Optional<Row> lock(UUID tenant, UUID id);
  List<Row> pending(UUID tenant, UUID outlet);
  boolean decide(UUID id, String status, UUID order, UUID by, String reason);
  void stampSource(UUID tenant, UUID order);
}
