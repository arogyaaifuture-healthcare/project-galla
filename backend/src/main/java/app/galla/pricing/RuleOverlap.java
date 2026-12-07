package app.galla.pricing;
import app.galla.pricing.PriceResolver.Rule;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Two rules clash when they cover the same item, size or category, share a kind of order, can run in the same minute of the week and their
 * date ranges meet. Rules for different targets are not compared: an item rule beats a category rule by design, so that is not a clash.
 */
final class RuleOverlap {
  private static final int DAY = 1440; private static final int WEEK = 7 * DAY;
  private RuleOverlap() {}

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

  static boolean clash(Rule a, Rule b) {
    if (a.id() != null && a.id().equals(b.id())) return false;
    if (!sameTarget(a, b) || a.orderTypes().stream().noneMatch(b.orderTypes()::contains) || !datesMeet(a, b)) return false;
    for (var x : spans(a)) for (var y : spans(b)) if (x[0] < y[1] && y[0] < x[1]) return true;
    return false;
  }
}
