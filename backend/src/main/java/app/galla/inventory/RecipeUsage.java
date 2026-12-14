package app.galla.inventory;

import app.galla.inventory.ConsumptionRepository.BillLine;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Works out how much stock a sold line uses, from the recipes that were in force when the bill was made. */
final class RecipeUsage {
  /** {@code skip} is null when the line is covered by a recipe. */
  record Result(Map<UUID, BigDecimal> items, String skip) {}
  private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
  private final RecipeRepository recipes;
  RecipeUsage(RecipeRepository recipes) { this.recipes = recipes; }

  private static final int EMPTY = 0, UNTRACKED = 1, USABLE = 2;

  Result of(UUID tenant, UUID outlet, BillLine l, BigDecimal qty, Instant at) {
    var items = new HashMap<UUID, BigDecimal>();
    var item = recipes.effective(tenant, outlet, "MENU_ITEM", l.menuItemId(), at);
    int best = -1;
    if (l.variantId() != null) {
      var v = recipes.effective(tenant, outlet, "VARIANT", l.variantId(), at);
      if (v.isPresent()) {
        best = add(items, v.get().id(), outlet, qty);
        if (v.get().inherit() && item.isPresent()) best = Math.max(best, add(items, item.get().id(), outlet, qty.multiply(v.get().portionFactor())));
      }
    } else if (item.isPresent()) {
      best = add(items, item.get().id(), outlet, qty.multiply(item.get().portionFactor()));
    }
    String skip = best == USABLE ? null : best == EMPTY ? "RECIPE_EMPTY" : best == UNTRACKED ? "ITEM_NOT_TRACKED" : "NO_RECIPE";
    for (UUID m : l.modifierIds()) {
      var mr = recipes.effective(tenant, outlet, "MODIFIER", m, at);
      if (mr.isPresent()) add(items, mr.get().id(), outlet, qty);
    }
    return new Result(items, skip);
  }

  /** Adds one recipe's gross use (wastage included) to {@code into}. Returns EMPTY, UNTRACKED or USABLE. */
  private int add(Map<UUID, BigDecimal> into, UUID recipe, UUID outlet, BigDecimal factor) {
    var lines = recipes.lines(recipe, outlet);
    if (lines.isEmpty()) return EMPTY;
    int r = UNTRACKED;
    for (var ln : lines) {
      if (!ln.tracked()) continue;
      var gross = ln.quantityBase().multiply(HUNDRED).divide(HUNDRED.subtract(ln.wastagePercent()), 8, RoundingMode.HALF_UP).multiply(factor);
      into.merge(ln.stockItemId(), gross, BigDecimal::add);
      r = USABLE;
    }
    return r;
  }
}
