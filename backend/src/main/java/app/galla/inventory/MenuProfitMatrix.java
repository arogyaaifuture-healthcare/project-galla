package app.galla.inventory;

import app.galla.inventory.StockOpsDtos.MenuProfitRow;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Sorts dishes into stars, workhorses, puzzles and dogs. Pure arithmetic, no database: a dish is popular when it sells at least 70% of
 * an even share of all portions, and profitable when its margin per portion is at least the portion-weighted average margin.
 * Dishes without a recipe cost are never guessed; they are listed as COST_UNKNOWN.
 */
final class MenuProfitMatrix {
  static final int MIN_DISHES = 4;
  private static final BigDecimal POPULAR_SHARE = new BigDecimal("0.7"), HUNDRED = BigDecimal.valueOf(100), FIVE = BigDecimal.valueOf(5);

  /** A dish with what it sold in the period. cost is null when the recipe is missing or its stock costs are not known. */
  record Dish(String targetType, UUID targetId, String name, BigDecimal price, BigDecimal cost, BigDecimal quantity, BigDecimal revenue) {}
  record Result(boolean enoughData, BigDecimal averageMargin, List<MenuProfitRow> rows) {}

  private MenuProfitMatrix() {}

  static Result classify(List<Dish> dishes) {
    var rated = new ArrayList<Dish>();
    for (var d : dishes) if (d.cost() != null && d.quantity().signum() > 0) rated.add(d);
    boolean enough = rated.size() >= MIN_DISHES;
    BigDecimal totalQty = BigDecimal.ZERO, totalMargin = BigDecimal.ZERO;
    for (var d : rated) { totalQty = totalQty.add(d.quantity()); totalMargin = totalMargin.add(portionMargin(d).multiply(d.quantity())); }
    BigDecimal avg = totalQty.signum() == 0 ? BigDecimal.ZERO : totalMargin.divide(totalQty, 2, RoundingMode.HALF_UP);
    BigDecimal popularLine = enough ? totalQty.multiply(POPULAR_SHARE).divide(BigDecimal.valueOf(rated.size()), 4, RoundingMode.HALF_UP) : BigDecimal.ZERO;

    var rows = new ArrayList<MenuProfitRow>();
    for (var d : dishes) rows.add(row(d, enough, avg, popularLine));
    rows.sort(Comparator.comparingInt((MenuProfitRow r) -> order(r.group())).thenComparing(MenuProfitRow::profit, Comparator.nullsLast(Comparator.reverseOrder())).thenComparing(MenuProfitRow::name));
    return new Result(enough, enough ? avg : null, rows);
  }

  private static BigDecimal portionMargin(Dish d) {
    return d.revenue().divide(d.quantity(), 4, RoundingMode.HALF_UP).subtract(d.cost());
  }

  private static MenuProfitRow row(Dish d, boolean enough, BigDecimal avg, BigDecimal popularLine) {
    boolean sold = d.quantity().signum() > 0;
    BigDecimal sellPrice = sold ? d.revenue().divide(d.quantity(), 2, RoundingMode.HALF_UP) : d.price();
    BigDecimal cost = d.cost() == null ? null : d.cost().setScale(2, RoundingMode.HALF_UP);
    BigDecimal margin = cost == null || sellPrice == null ? null : sellPrice.subtract(cost).setScale(2, RoundingMode.HALF_UP);
    BigDecimal profit = margin == null || !sold ? null : margin.multiply(d.quantity()).setScale(2, RoundingMode.HALF_UP);
    boolean below = margin != null && margin.signum() < 0;
    String group, advice; BigDecimal suggested = null;
    if (cost == null) {
      group = "COST_UNKNOWN"; advice = "Add a recipe with stock costs to see this dish's profit.";
    } else if (!sold) {
      group = "NO_SALES"; advice = "Not sold in this period. Keep it only if guests ask for it.";
    } else if (!enough) {
      group = "TOO_FEW"; advice = "Needs at least " + MIN_DISHES + " dishes with a recipe and sales to compare. Margin is ₹" + margin.toPlainString() + " per portion.";
    } else {
      boolean popular = d.quantity().compareTo(popularLine) >= 0, profitable = margin.compareTo(avg) >= 0;
      if (popular && profitable) { group = "STAR"; advice = "Keep it as it is and put it first on the menu."; }
      else if (popular) {
        group = "WORKHORSE";
        var rise = rise(margin, avg, sellPrice);
        suggested = sellPrice.add(rise).setScale(2, RoundingMode.HALF_UP);
        advice = "Guests love it but it earns less than average. Try raising the price by ₹" + rise.toPlainString() + " or trimming the portion cost.";
      } else if (profitable) { group = "PUZZLE"; advice = "Earns well but few order it. Feature it on the table QR and tell the captains to suggest it."; }
      else { group = "DOG"; advice = "Sells little and earns little. Rework the recipe or take it off the menu."; }
    }
    if (below) advice = "This dish costs more than it sells for. " + advice;
    return new MenuProfitRow(d.targetType(), d.targetId(), d.name(), d.price(), cost, margin, d.quantity(), d.revenue().setScale(2, RoundingMode.HALF_UP), profit, group, advice, suggested, below);
  }

  /** Price rise to close the gap to the average margin, at least ₹5, at most 10% of the price, in steps of ₹5. */
  static BigDecimal rise(BigDecimal margin, BigDecimal avg, BigDecimal price) {
    var gap = avg.subtract(margin).max(BigDecimal.ZERO);
    var cap = price.divide(BigDecimal.TEN, 2, RoundingMode.HALF_UP);
    var wanted = gap.min(cap);
    var stepped = wanted.divide(FIVE, 0, RoundingMode.HALF_UP).multiply(FIVE);
    return stepped.max(FIVE).min(HUNDRED);
  }

  private static int order(String g) {
    return switch (g) { case "STAR" -> 0; case "WORKHORSE" -> 1; case "PUZZLE" -> 2; case "DOG" -> 3; case "TOO_FEW" -> 4; case "COST_UNKNOWN" -> 5; default -> 6; };
  }
}
