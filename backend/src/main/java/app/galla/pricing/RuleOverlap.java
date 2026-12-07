package app.galla.pricing;
import app.galla.pricing.PriceResolver.Rule;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Two rules clash when some order line could match both, they share a kind of order, can run in the same minute of the week and their date ranges meet.
 * The same item, size or category clash. So do a category rule and a rule for an item or size inside that category, and a percent-off rule for an item and a
 * rule for one of its sizes (a fixed price on an item never touches sized lines). {@link #winner} says which of two clashing rules the resolver picks.
 */
final class RuleOverlap {
  private static final int DAY = 1440; private static final int WEEK = 7 * DAY;
  private RuleOverlap() {}

  /** A rule with the item and category it ends up touching. */
  record Located(Rule rule, UUID item, UUID category, Set<UUID> tables) {
    /** For a rule that is not limited to tables. */
    Located(Rule rule, UUID item, UUID category) { this(rule, item, category, null); }
  }

  /** THIS when {@code me} is chosen over {@code other}, OTHER when the other is, LOWER_PRICE when only the lower price can decide (same priority, same kind of target). */
  static String winner(Rule me, Rule other) {
    if (me.priority() != other.priority()) return me.priority() > other.priority() ? "THIS" : "OTHER";
    if (PriceResolver.specificity(me) != PriceResolver.specificity(other)) return PriceResolver.specificity(me) > PriceResolver.specificity(other) ? "THIS" : "OTHER";
    if (PriceResolver.tableSpecificity(me) != PriceResolver.tableSpecificity(other)) return PriceResolver.tableSpecificity(me) > PriceResolver.tableSpecificity(other) ? "THIS" : "OTHER";
    return "LOWER_PRICE";
  }

  /** Rules for every table meet anything; two limited rules meet only when they share a table. {@code tables} is null for a rule that is not limited. */
  static boolean tablesMeet(Located a, Located b) {
    if (a.tables() == null || b.tables() == null) return true;
    return a.tables().stream().anyMatch(b.tables()::contains);
  }

  static boolean targetsMeet(Located a, Located b) {
    var x = a.rule(); var y = b.rule();
    if (x.scope().equals(y.scope())) return sameTarget(x, y);
    if ("CATEGORY".equals(x.scope())) return x.categoryId() != null && x.categoryId().equals(b.category());
    if ("CATEGORY".equals(y.scope())) return y.categoryId() != null && y.categoryId().equals(a.category());
    var item = "ITEM".equals(x.scope()) ? a : b; var size = item == a ? b : a;
    return item.rule().percentBased() && item.rule().itemId() != null && item.rule().itemId().equals(size.item());
  }

  static boolean sameTarget(Rule a, Rule b) {
    return a.scope().equals(b.scope()) && Objects.equals(a.itemId(), b.itemId()) && Objects.equals(a.variantId(), b.variantId()) && Objects.equals(a.categoryId(), b.categoryId());
  }

  /** Minutes of the week (Monday 00:00 = 0) in which the window runs, as [from, to) pairs. A window crossing midnight on Sunday wraps to Monday. */
  static List<int[]> spans(Rule r) {
    var out = new ArrayList<int[]>();
    int s = r.start().getHour() * 60 + r.start().getMinute(), e = r.end().getHour() * 60 + r.end().getMinute();
    int length = e > s ? e - s : DAY - s + e;
    for (var d : r.weekdays()) {
      int from = (d - 1) * DAY + s, to = from + length;
      if (to <= WEEK) out.add(new int[] {from, to}); else { out.add(new int[] {from, WEEK}); out.add(new int[] {0, to - WEEK}); }
    }
    return out;
  }

  private static boolean datesMeet(Rule a, Rule b) {
    boolean aEndsBefore = a.validTo() != null && b.validFrom() != null && a.validTo().isBefore(b.validFrom());
    boolean bEndsBefore = b.validTo() != null && a.validFrom() != null && b.validTo().isBefore(a.validFrom());
    return !aEndsBefore && !bEndsBefore;
  }

  static boolean clash(Located a, Located b) {
    var x = a.rule(); var y = b.rule();
    if (x.id() != null && x.id().equals(y.id())) return false;
    if (!targetsMeet(a, b) || !tablesMeet(a, b) || x.orderTypes().stream().noneMatch(y.orderTypes()::contains) || !datesMeet(x, y)) return false;
    for (var p : spans(x)) for (var q : spans(y)) if (p[0] < q[1] && q[0] < p[1]) return true;
    return false;
  }

  /** For two rules of the same kind of target, whose item and category are not needed. */
  static boolean clash(Rule a, Rule b) { return clash(new Located(a, a.itemId(), a.categoryId()), new Located(b, b.itemId(), b.categoryId())); }
}
