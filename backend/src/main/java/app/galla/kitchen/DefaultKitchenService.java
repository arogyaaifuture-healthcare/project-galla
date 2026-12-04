package app.galla.kitchen;
import app.galla.common.ApiException;
import app.galla.kitchen.KitchenDtos.*;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Plan S8: under the station's warning time a card is normal, up to its late time it is a warning, beyond that it is late. Stations default to 10 and 20 minutes. */
@Service
class DefaultKitchenService implements KitchenService {
  private final KitchenRepository repo; private final Clock clock;
  DefaultKitchenService(KitchenRepository repo, Clock clock) { this.repo = repo; this.clock = clock; }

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
      list.add(new Item(r.itemName(), r.quantity(), r.notes() == null || r.notes().isBlank() ? null : r.notes().trim(), mods.getOrDefault(r.itemId(), List.of())));
      if (!cards.containsKey(r.kotId())) {
        var age = Duration.between(r.sentAt(), now).isNegative() ? Duration.ZERO : Duration.between(r.sentAt(), now);
        var card = new Card(r.kotId(), r.kotNo(), r.orderId(), r.orderNo(), r.orderType(), r.tableName(), r.sentAt(), age.toMinutes(), level(age, r.warnMinutes(), r.lateMinutes()), list);
        cards.put(r.kotId(), card); stations.get(key).add(card);
      }
    }
    var out = new ArrayList<Station>();
    stations.forEach((k, v) -> out.add(new Station(ids.get(k), names.get(k), meta.get(k)[0], meta.get(k)[1], v)));
    return new Board(now, out);
  }
}
