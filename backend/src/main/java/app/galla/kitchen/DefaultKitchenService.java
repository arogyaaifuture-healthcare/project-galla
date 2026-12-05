package app.galla.kitchen;
import app.galla.common.ApiException;
import app.galla.kitchen.KitchenDtos.*;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Plan S8: under the station's warning time a card is normal, up to its late time it is a warning, beyond that it is late. Stations default to 10 and 20 minutes. */
@Service
class DefaultKitchenService implements KitchenService {
  private final KitchenRepository repo; private final Clock clock; private final app.galla.audit.AuditLog audit;
  DefaultKitchenService(KitchenRepository repo, Clock clock, app.galla.audit.AuditLog audit) { this.repo = repo; this.clock = clock; this.audit = audit; }

  private static final List<String> ORDER = List.of("NEW", "PREPARING", "READY", "SERVED");
  /** Plan 25.13: forward by one, NEW straight to READY, and back by one. Everything else is refused. */
  static boolean allowed(String from, String to) {
    int a = ORDER.indexOf(from), b = ORDER.indexOf(to);
    return a >= 0 && b >= 0 && (b - a == 1 || b - a == -1 || (from.equals("NEW") && to.equals("READY")));
  }
  /** A ticket is DONE (no timer, no colour) once every line is ready or served. */
  static String cardLevel(String timeLevel, List<Item> items) {
    return items.stream().allMatch(i -> "READY".equals(i.status()) || "SERVED".equals(i.status())) ? "DONE" : timeLevel;
  }
  private static ApiException illegal(String from, String to) { return ApiException.conflict("ILLEGAL_KITCHEN_TRANSITION", "A line that is " + from.toLowerCase() + " cannot be moved to " + to.toLowerCase()); }

  @Override @Transactional public Moved setStatus(UUID t, UUID user, UUID itemId, String to) {
    var i = repo.item(t, itemId).orElseThrow(() -> ApiException.notFound("Order item"));
    if (i.kotId() == null) throw ApiException.conflict("ITEM_NOT_SENT", "This item has not been sent to the kitchen yet");
    if (!"ACTIVE".equals(i.status())) throw ApiException.conflict("ITEM_NOT_ACTIVE", "This item was cancelled");
    if (!allowed(i.kitchenStatus(), to)) throw illegal(i.kitchenStatus(), to);
    if (!repo.setStatus(t, itemId, i.kitchenStatus(), to, clock.instant())) throw ApiException.conflict("KITCHEN_STATUS_CHANGED", "Someone else just changed this item. Refresh and try again.");
    audit.record(app.galla.audit.AuditEvent.tenantUser(t, user, "KITCHEN_STATUS", "order_item", itemId, java.util.Map.of("from", i.kitchenStatus(), "to", to)));
    return new Moved(1);
  }

  @Override @Transactional public Moved bump(UUID t, UUID user, UUID kotId) {
    var items = repo.kotItems(t, kotId);
    if (items.isEmpty()) throw ApiException.notFound("Kitchen ticket");
    int moved = 0; var now = clock.instant();
    for (var i : items) {
      int idx = ORDER.indexOf(i.kitchenStatus());
      if (idx < 0 || idx >= ORDER.size() - 1) continue;
      if (repo.setStatus(t, i.id(), i.kitchenStatus(), ORDER.get(idx + 1), now)) moved++;
    }
    if (moved == 0) throw ApiException.conflict("NOTHING_TO_BUMP", "Every item on this ticket is already served");
    audit.record(app.galla.audit.AuditEvent.tenantUser(t, user, "KOT_BUMPED", "kot", kotId, java.util.Map.of("items", moved)));
    return new Moved(moved);
  }

  static String level(Duration age, int warnMinutes, int lateMinutes) {
    if (age.compareTo(Duration.ofMinutes(lateMinutes)) > 0) return "LATE";
    return age.compareTo(Duration.ofMinutes(warnMinutes)) >= 0 ? "WARN" : "NORMAL";
  }

  @Override @Transactional(readOnly = true) public Board board(UUID t, UUID outlet) {
    if (!repo.outletExists(t, outlet)) throw ApiException.notFound("Outlet");
    var now = clock.instant(); var rows = repo.activeRows(t, outlet);
    var mods = repo.modifiers(t, rows.stream().map(KitchenRepository.Row::itemId).toList());
    var stations = new LinkedHashMap<String, List<Card>>(); var meta = new LinkedHashMap<String, int[]>(); var names = new LinkedHashMap<String, String>(); var ids = new LinkedHashMap<String, UUID>();
    var cards = new LinkedHashMap<UUID, Card>(); var items = new LinkedHashMap<UUID, List<Item>>();
    for (var r : rows) {
      String key = r.stationId() == null ? "none" : r.stationId().toString();
      if (!stations.containsKey(key)) { stations.put(key, new ArrayList<>()); meta.put(key, new int[] {r.warnMinutes(), r.lateMinutes()}); names.put(key, r.stationName() == null ? "No station" : r.stationName()); ids.put(key, r.stationId()); }
      var list = items.computeIfAbsent(r.kotId(), k -> new ArrayList<>());
      list.add(new Item(r.itemId(), r.itemName(), r.quantity(), r.notes() == null || r.notes().isBlank() ? null : r.notes().trim(), mods.getOrDefault(r.itemId(), List.of()), r.kitchenStatus()));
      if (!cards.containsKey(r.kotId())) {
        var age = Duration.between(r.sentAt(), now).isNegative() ? Duration.ZERO : Duration.between(r.sentAt(), now);
        var card = new Card(r.kotId(), r.kotNo(), r.orderId(), r.orderNo(), r.orderType(), r.tableName(), r.sentAt(), age.toMinutes(), level(age, r.warnMinutes(), r.lateMinutes()), list);
        cards.put(r.kotId(), card); stations.get(key).add(card);
      }
    }
    // a ticket whose lines are all ready or served stops being timed
    for (var e : new ArrayList<>(cards.entrySet())) {
      var c = e.getValue(); var lvl = cardLevel(c.level(), c.items());
      if (!lvl.equals(c.level())) { var nc = new Card(c.kotId(), c.kotNo(), c.orderId(), c.orderNo(), c.orderType(), c.tableName(), c.sentAt(), c.ageMinutes(), lvl, c.items()); stations.values().forEach(l -> l.replaceAll(x -> x.kotId().equals(nc.kotId()) ? nc : x)); }
    }
    var out = new ArrayList<Station>();
    stations.forEach((k, v) -> out.add(new Station(ids.get(k), names.get(k), meta.get(k)[0], meta.get(k)[1], v)));
    return new Board(now, out);
  }
}
