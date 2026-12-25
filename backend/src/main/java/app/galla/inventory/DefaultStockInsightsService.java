package app.galla.inventory;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.common.BusinessDate;
import app.galla.inventory.StockAlertDtos.*;
import app.galla.inventory.StockOpsDtos.*;
import app.galla.notify.EmailTemplates;
import app.galla.notify.NotificationService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultStockInsightsService implements StockInsightsService, StockDigest {
  private static final Logger log = LoggerFactory.getLogger(DefaultStockInsightsService.class);
  private static final int FIRST_HOUR = 8;
  private final StockInsightsRepository repo; private final InventoryRepository inv; private final NotificationService notifications; private final AuditLog audit; private final Clock clock;
  DefaultStockInsightsService(StockInsightsRepository repo, InventoryRepository inv, NotificationService notifications, AuditLog audit, Clock clock) {
    this.repo = repo; this.inv = inv; this.notifications = notifications; this.audit = audit; this.clock = clock;
  }
  private void requireOutlet(UUID t, UUID o) { if (!inv.outletExists(t, o)) throw ApiException.notFound("Outlet"); }

  @Override public List<FoodCostRow> foodCost(UUID t, UUID o) { requireOutlet(t, o); return repo.foodCost(t, o); }

  @Override public MenuProfitReport menuProfit(UUID t, UUID o, int days) {
    requireOutlet(t, o);
    days = Math.max(1, Math.min(365, days));
    var to = today(t, o); var from = to.minusDays(days - 1L);
    var costs = new HashMap<String, java.math.BigDecimal>();
    for (var c : repo.foodCost(t, o)) if (c.costComplete() && c.cost() != null) costs.put(c.targetType() + ":" + c.targetId(), c.cost());
    var dishes = new java.util.ArrayList<MenuProfitMatrix.Dish>();
    for (var s : repo.salesByDish(t, o, from, to)) {
      boolean variant = s.variantId() != null;
      var id = variant ? s.variantId() : s.itemId();
      var cost = costs.get((variant ? "VARIANT:" : "MENU_ITEM:") + id);
      dishes.add(new MenuProfitMatrix.Dish(variant ? "VARIANT" : "MENU_ITEM", id, s.name(), s.price(), cost, s.quantity(), s.revenue()));
    }
    var r = MenuProfitMatrix.classify(dishes);
    return new MenuProfitReport(from, to, days, r.enoughData(), r.averageMargin(), r.rows());
  }

  @Override public PriceAlertReport priceAlerts(UUID t, UUID o, int days, int minMargin) {
    requireOutlet(t, o);
    days = Math.max(1, Math.min(365, days)); minMargin = Math.max(1, Math.min(99, minMargin));
    var now = clock.instant();
    var points = repo.priceRises(t, o, now.minus(java.time.Duration.ofDays(365)), now.minus(java.time.Duration.ofDays(days)));
    var uses = new HashMap<UUID, List<String>>();
    for (var u : repo.dishesUsing(t, o, points.stream().map(StockInsightsRepository.PricePoint::itemId).toList())) uses.computeIfAbsent(u.itemId(), k -> new java.util.ArrayList<>()).add(u.dish());
    var rises = new java.util.ArrayList<PriceRise>();
    for (var p : points) {
      var change = p.latest().subtract(p.previous()).multiply(java.math.BigDecimal.valueOf(100)).divide(p.previous(), 1, java.math.RoundingMode.HALF_UP);
      if (change.compareTo(java.math.BigDecimal.valueOf(5)) < 0) continue;       // small wobbles are not worth an alert
      boolean perThousand = "g".equals(p.unit()) || "ml".equals(p.unit());
      var scale = perThousand ? java.math.BigDecimal.valueOf(1000) : java.math.BigDecimal.ONE;
      var label = "g".equals(p.unit()) ? "kg" : "ml".equals(p.unit()) ? "litre" : p.unit();
      var dishes = uses.getOrDefault(p.itemId(), List.of());
      rises.add(new PriceRise(p.itemId(), p.name(), label, p.previous().multiply(scale).setScale(2, java.math.RoundingMode.HALF_UP), p.latest().multiply(scale).setScale(2, java.math.RoundingMode.HALF_UP), change, p.on(), dishes.size() > 6 ? dishes.subList(0, 6) : dishes));
    }
    var low = new java.util.ArrayList<LowMarginDish>();
    for (var c : repo.foodCost(t, o)) {
      if (!c.costComplete() || c.cost() == null || c.price() == null || c.price().signum() <= 0) continue;
      var margin = c.price().subtract(c.cost()).multiply(java.math.BigDecimal.valueOf(100)).divide(c.price(), 1, java.math.RoundingMode.HALF_UP);
      if (margin.compareTo(java.math.BigDecimal.valueOf(minMargin)) < 0) low.add(new LowMarginDish(c.targetType(), c.targetId(), c.parentName() == null ? c.name() : c.parentName() + " - " + c.name(), c.price(), c.cost(), margin));
    }
    low.sort(java.util.Comparator.comparing(LowMarginDish::marginPercent));
    return new PriceAlertReport(days, java.math.BigDecimal.valueOf(minMargin), rises, low.size() > 200 ? low.subList(0, 200) : low);
  }

  @Override public VarianceReport variance(UUID t, UUID o, LocalDate from, LocalDate to) {
    requireOutlet(t, o);
    if (from == null || to == null || to.isBefore(from) || java.time.temporal.ChronoUnit.DAYS.between(from, to) > 366) throw StockLedger.bad("BAD_DATES", "Pick a start date and an end date that is not before it, at most a year apart.");
    var rows = new java.util.ArrayList<VarianceRow>();
    var missing = java.math.BigDecimal.ZERO; var extra = java.math.BigDecimal.ZERO;
    for (var f : repo.flows(t, o, from, to)) {
      var other = f.closing().subtract(f.opening()).subtract(f.bought()).subtract(f.transfersIn()).subtract(f.transfersOut()).subtract(f.used()).subtract(f.wasted()).subtract(f.found());
      var expected = f.closing().subtract(f.found());
      var pct = expected.signum() > 0 ? f.found().multiply(java.math.BigDecimal.valueOf(100)).divide(expected, 1, java.math.RoundingMode.HALF_UP) : null;
      boolean check = f.foundValue().signum() < 0 && (pct == null || pct.abs().compareTo(java.math.BigDecimal.valueOf(5)) >= 0);
      if (f.foundValue().signum() < 0) missing = missing.add(f.foundValue().negate()); else extra = extra.add(f.foundValue());
      rows.add(new VarianceRow(f.itemId(), f.name(), f.unit(), f.opening(), f.bought(), f.transfersIn(), f.transfersOut(), f.used(), f.wasted(), f.found(), other, f.closing(), f.foundValue(), pct, check));
    }
    return new VarianceReport(from, to, missing.setScale(2, java.math.RoundingMode.HALF_UP), extra.setScale(2, java.math.RoundingMode.HALF_UP), rows);
  }

  @Override public LowStockSettingsView lowSettings(UUID t, UUID o) {
    requireOutlet(t, o);
    var s = repo.settings(t, o);
    return new LowStockSettingsView(s.enabled(), s.recipients());
  }
  @Override @Transactional public LowStockSettingsView saveLowSettings(UUID t, UUID user, UUID o, LowStockSettingsIn in) {
    requireOutlet(t, o);
    var list = in.recipients() == null ? List.<String>of() : in.recipients().stream().map(String::trim).filter(s -> !s.isEmpty()).map(String::toLowerCase).distinct().toList();
    repo.saveSettings(t, o, in.enabled(), list);
    audit.record(AuditEvent.tenantUser(t, user, "LOW_STOCK_ALERT_CHANGED", "outlet", o, Map.of("enabled", in.enabled(), "recipients", list.size())));
    return new LowStockSettingsView(in.enabled(), list);
  }

  private Map<String, String> vars(String outletName, LocalDate date, List<StockInsightsRepository.LowItem> low) {
    var v = new HashMap<String, String>();
    v.put("outlet", outletName); v.put("date", date.toString()); v.put("count", String.valueOf(low.size()));
    v.put("items", EmailTemplates.rows(low.stream().map(i -> new String[] {i.name(), i.onHand().stripTrailingZeros().toPlainString() + " " + i.unit(), i.reorder().stripTrailingZeros().toPlainString() + " " + i.unit()}).toList()));
    return v;
  }
  private int queue(UUID t, List<String> recipients, Map<String, String> v, String dedupe) {
    return recipients.isEmpty() ? notifications.emailOwners(t, "LOW_STOCK", v, dedupe) : notifications.emailAddresses(t, recipients, "LOW_STOCK", v, dedupe);
  }
  private LocalDate today(UUID t, UUID o) { var c = inv.clock(t, o); return BusinessDate.of(clock.instant(), c.timezone(), c.dayStartHour()); }

  @Override @Transactional public LowStockSendOut sendLowNow(UUID t, UUID user, UUID o) {
    requireOutlet(t, o);
    var low = repo.lowItems(t, o); var d = today(t, o);
    if (low.isEmpty()) return new LowStockSendOut(0, 0, d);
    int n = queue(t, repo.settings(t, o).recipients(), vars(repo.outletName(t, o), d, low), "lowstock-now:" + o + ":" + clock.millis());
    audit.record(AuditEvent.tenantUser(t, user, "LOW_STOCK_ALERT_SENT", "outlet", o, Map.of("items", low.size(), "emails", n)));
    return new LowStockSendOut(n, low.size(), d);
  }

  @Override public int sendDueLowStock() {
    int total = 0;
    for (var a : repo.alertOutlets()) {
      try {
        var c = inv.clock(a.tenant(), a.outlet());
        if (clock.instant().atZone(ZoneId.of(c.timezone())).getHour() < FIRST_HOUR) continue;
        var d = BusinessDate.of(clock.instant(), c.timezone(), c.dayStartHour());
        var low = repo.lowItems(a.tenant(), a.outlet());
        if (low.isEmpty()) continue;
        total += queue(a.tenant(), a.recipients(), vars(a.name(), d, low), "lowstock:" + a.outlet() + ":" + d);
      } catch (RuntimeException e) { log.warn("Low-stock alert skipped for outlet {}", a.outlet(), e); }
    }
    return total;
  }

  @Override public String endOfDayLines(UUID t, UUID o, LocalDate d) {
    try {
      var sb = new StringBuilder();
      var low = repo.lowItems(t, o);
      var wastage = repo.movementValue(t, o, d, List.of("WASTAGE")); var used = repo.movementValue(t, o, d, List.of("SALE", "SALE_REVERSAL"));
      if (!low.isEmpty()) {
        sb.append("Stock running low (").append(low.size()).append("): ").append(String.join(", ", low.stream().limit(8).map(i -> i.name() + " " + i.onHand().stripTrailingZeros().toPlainString() + " " + i.unit()).toList()));
        if (low.size() > 8) sb.append(" and ").append(low.size() - 8).append(" more");
        sb.append('\n');
      }
      if (wastage.signum() > 0) sb.append("Wastage written off: ₹").append(wastage.toPlainString()).append('\n');
      if (used.signum() > 0) sb.append("Stock used by sales (at cost): ₹").append(used.toPlainString()).append('\n');
      return sb.toString();
    } catch (RuntimeException e) {
      log.warn("Could not build the stock lines for the day summary", e);
      return "";
    }
  }
}
