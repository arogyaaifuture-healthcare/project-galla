package app.galla.pricing;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Time-based price rules (plan 25.5), pure and deterministic so the server, tests and later an offline terminal all give the same answer.
 * One rule wins, never several: highest priority, then the more specific scope (size beats item beats category), then the narrower tables
 * (named tables beat an area, which beats every table), then the lower price, then the lower rule id.
 */
public final class PriceResolver {
  private PriceResolver() {}

  public record Rule(UUID id, String name, String scope, UUID itemId, UUID variantId, UUID categoryId, Set<Integer> weekdays, LocalTime start, LocalTime end,
      LocalDate validFrom, LocalDate validTo, Set<String> orderTypes, String action, BigDecimal price, BigDecimal percentOff, int priority,
      BigDecimal percentMore, Set<UUID> tableIds, Set<UUID> areaIds) {
    /** A rule for every table, as all rules were before tables were added. */
    public Rule(UUID id, String name, String scope, UUID itemId, UUID variantId, UUID categoryId, Set<Integer> weekdays, LocalTime start, LocalTime end,
        LocalDate validFrom, LocalDate validTo, Set<String> orderTypes, String action, BigDecimal price, BigDecimal percentOff, int priority) {
      this(id, name, scope, itemId, variantId, categoryId, weekdays, start, end, validFrom, validTo, orderTypes, action, price, percentOff, priority, null, Set.of(), Set.of());
    }
    /** True when the rule is limited to some tables or areas. */
    public boolean tableRestricted() { return !tableIds.isEmpty() || !areaIds.isEmpty(); }
    /** Percent-based rules (off or extra) can apply to a sized item as a whole; a fixed price cannot. */
    public boolean percentBased() { return "PERCENT_OFF".equals(action) || "PERCENT_MORE".equals(action); }
  }
  public record Resolved(Rule rule, BigDecimal price) {}

  /** The price this rule gives for a list price (percent off is taken from the list price of the item or size, not from modifiers). */
  public static BigDecimal priceFor(Rule r, BigDecimal listPrice) {
    if ("PRICE_OVERRIDE".equals(r.action())) return r.price().setScale(2, RoundingMode.HALF_UP);
    if ("PERCENT_MORE".equals(r.action())) return listPrice.multiply(BigDecimal.valueOf(100).add(r.percentMore())).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
    return listPrice.multiply(BigDecimal.valueOf(100).subtract(r.percentOff())).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
  }

  /**
   * The window starts on the stated weekday and valid dates; one that crosses midnight is still on the next morning, so Monday 22:00 to 02:00
   * is active on Tuesday 01:00 and Monday 01:00 belongs to Sunday's window. {@code end == start} never matches.
   */
  public static boolean inWindow(Rule r, LocalDateTime now) {
    if (r.start().equals(r.end())) return false;
    for (var day : List.of(now.toLocalDate(), now.toLocalDate().minusDays(1))) {
      if (!r.weekdays().contains(day.getDayOfWeek().getValue())) continue;
      if (r.validFrom() != null && day.isBefore(r.validFrom())) continue;
      if (r.validTo() != null && day.isAfter(r.validTo())) continue;
      var from = day.atTime(r.start());
      var to = r.end().isAfter(r.start()) ? day.atTime(r.end()) : day.plusDays(1).atTime(r.end());
      if (!now.isBefore(from) && now.isBefore(to)) return true;
    }
    return false;
  }

  /** A fixed-price rule on a whole item only applies to lines without a size, since one price cannot fit every size. */
  static boolean covers(Rule r, UUID itemId, UUID variantId, UUID categoryId) {
    return switch (r.scope()) {
      case "VARIANT" -> variantId != null && variantId.equals(r.variantId());
      case "ITEM" -> itemId.equals(r.itemId()) && (variantId == null || r.percentBased());
      case "CATEGORY" -> categoryId != null && categoryId.equals(r.categoryId());
      default -> false;
    };
  }
  static int specificity(Rule r) { return switch (r.scope()) { case "VARIANT" -> 3; case "ITEM" -> 2; default -> 1; }; }
  /** Named tables beat a whole area, which beats a rule for every table. */
  static int tableSpecificity(Rule r) { return !r.tableIds().isEmpty() ? 2 : !r.areaIds().isEmpty() ? 1 : 0; }

  /** A rule without tables covers every order; one with tables covers only dine-in orders at one of them, or in one of its areas. */
  static boolean coversTable(Rule r, UUID tableId, UUID areaId) {
    if (!r.tableRestricted()) return true;
    return tableId != null && (r.tableIds().contains(tableId) || (areaId != null && r.areaIds().contains(areaId)));
  }

  public static Optional<Resolved> resolve(List<Rule> rules, ZoneId zone, Instant at, String orderType, UUID itemId, UUID variantId, UUID categoryId, BigDecimal listPrice) {
    return resolve(rules, zone, at, orderType, null, null, itemId, variantId, categoryId, listPrice);
  }

  public static Optional<Resolved> resolve(List<Rule> rules, ZoneId zone, Instant at, String orderType, UUID tableId, UUID areaId, UUID itemId, UUID variantId, UUID categoryId, BigDecimal listPrice) {
    var now = at.atZone(zone).toLocalDateTime();
    return rules.stream()
        .filter(r -> r.orderTypes().contains(orderType) && coversTable(r, tableId, areaId) && covers(r, itemId, variantId, categoryId) && inWindow(r, now))
        .map(r -> new Resolved(r, priceFor(r, listPrice)))
        .min(Comparator.<Resolved>comparingInt(x -> -x.rule().priority()).thenComparingInt(x -> -specificity(x.rule())).thenComparingInt(x -> -tableSpecificity(x.rule()))
            .thenComparing(Resolved::price).thenComparing(x -> x.rule().id().toString()));
  }
}
