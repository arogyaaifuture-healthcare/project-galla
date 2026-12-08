package app.galla.menutimes;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.menutimes.MenuTimeDtos.*;
import app.galla.menutimes.MenuTimeRepository.Stored;
import app.galla.menutimes.MenuTimeRepository.Window;
import java.time.Clock;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultMenuTimeService implements MenuTimeService {
  private final MenuTimeRepository repo; private final AuditLog audit; private final Clock clock;
  DefaultMenuTimeService(MenuTimeRepository repo, AuditLog audit, Clock clock) { this.repo = repo; this.audit = audit; this.clock = clock; }
  private static ApiException invalid(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }
  private ZoneId zone(UUID t, UUID outlet) { return ZoneId.of(repo.outletTimezone(t, outlet).orElseThrow(() -> ApiException.notFound("Outlet"))); }

  private MenuTimeView view(Stored s, ZoneId zone) {
    var w = s.window(); var now = clock.instant().atZone(zone).toLocalDateTime();
    return new MenuTimeView(w.id(), w.name(), new ArrayList<>(new TreeSet<>(w.weekdays())), MenuWindows.hhmm(w.start()), MenuWindows.hhmm(w.end()), new ArrayList<>(w.categoryIds()), s.categoryNames(), w.active(), w.active() && MenuWindows.inWindow(w, now));
  }
  @Override public List<MenuTimeView> windows(UUID t, UUID outlet) { var z = zone(t, outlet); return repo.windows(t, outlet).stream().map(s -> view(s, z)).toList(); }

  private Window build(UUID t, UUID outlet, UUID id, MenuTimeBody in) {
    var name = in.name().trim();
    if (name.isEmpty()) throw invalid("NAME_REQUIRED", "Give this menu time a name");
    var start = LocalTime.parse(in.startTime()); var end = LocalTime.parse(in.endTime());
    if (start.equals(end)) throw invalid("MENU_TIME_EMPTY", "The start and end time cannot be the same");
    Set<UUID> cats = new TreeSet<>(in.categoryIds());
    if (repo.categoriesInOutlet(t, outlet, cats) != cats.size()) throw ApiException.notFound("Category");
    if (repo.nameTaken(t, outlet, name, id)) throw ApiException.conflict("MENU_TIME_NAME_TAKEN", "There is already a menu time called " + name);
    return new Window(id, name, new TreeSet<>(in.weekdays()), start, end, cats, in.active() == null || in.active());
  }
  private static Map<String, Object> data(UUID outlet, Window w) {
    var d = new LinkedHashMap<String, Object>(); d.put("outletId", outlet.toString()); d.put("name", w.name()); d.put("weekdays", new TreeSet<>(w.weekdays()).toString());
    d.put("start", MenuWindows.hhmm(w.start())); d.put("end", MenuWindows.hhmm(w.end())); d.put("categories", w.categoryIds().size()); d.put("active", w.active()); return d;
  }

  @Override @Transactional public MenuTimeView create(UUID t, UUID user, UUID outlet, MenuTimeBody in) {
    var z = zone(t, outlet); var w = build(t, outlet, null, in);
    var id = repo.insert(t, outlet, w); repo.bumpMenuVersion(t, outlet);
    audit.record(AuditEvent.tenantUser(t, user, "MENU_TIME_CREATED", "menu_time", id, data(outlet, w)));
    return view(repo.window(t, id).orElseThrow(), z);
  }
  @Override @Transactional public MenuTimeView replace(UUID t, UUID user, UUID id, MenuTimeBody in) {
    var outlet = repo.windowOutlet(t, id).orElseThrow(() -> ApiException.notFound("Menu time")); var z = zone(t, outlet);
    var w = build(t, outlet, id, in); repo.update(t, id, w); repo.bumpMenuVersion(t, outlet);
    audit.record(AuditEvent.tenantUser(t, user, "MENU_TIME_CHANGED", "menu_time", id, data(outlet, w)));
    return view(repo.window(t, id).orElseThrow(), z);
  }
  @Override @Transactional public void delete(UUID t, UUID user, UUID id) {
    var cur = repo.window(t, id).orElseThrow(() -> ApiException.notFound("Menu time")); var outlet = repo.windowOutlet(t, id).orElseThrow();
    repo.delete(t, id); repo.bumpMenuVersion(t, outlet);
    audit.record(AuditEvent.tenantUser(t, user, "MENU_TIME_DELETED", "menu_time", id, data(outlet, cur.window())));
  }

  @Override public Map<UUID, CategoryTiming> timings(UUID t, UUID outlet) {
    var now = clock.instant().atZone(zone(t, outlet)).toLocalDateTime();
    var active = repo.windows(t, outlet).stream().map(Stored::window).filter(Window::active).toList();
    var byCategory = new LinkedHashMap<UUID, List<Window>>();
    for (var w : active) for (var c : w.categoryIds()) byCategory.computeIfAbsent(c, k -> new ArrayList<>()).add(w);
    var out = new LinkedHashMap<UUID, CategoryTiming>();
    byCategory.forEach((c, ws) -> out.put(c, new CategoryTiming(ws.stream().anyMatch(w -> MenuWindows.inWindow(w, now)), ws.stream().map(MenuWindows::label).collect(Collectors.joining(", ")))));
    return out;
  }
  @Override public Optional<String> refusal(UUID t, UUID outlet, UUID categoryId) {
    if (categoryId == null) return Optional.empty();
    var timing = timings(t, outlet).get(categoryId);
    if (timing == null || timing.servedNow()) return Optional.empty();
    var name = repo.categoryName(t, outlet, categoryId).orElse("This category");
    return Optional.of(name + " is not served right now. It is served: " + timing.servedDuring());
  }
}
