package app.galla.inventory;

import app.galla.inventory.InventoryRepository.Level;
import java.math.BigDecimal;

/** How an outflow is valued. This is the same rule the database trigger checks, so both must change together. */
final class Costing {
  private Costing() {}
  record Cost(String basis, BigDecimal unit) {}
  static Cost outflow(Level lv) {
    if (lv.onHand().signum() > 0 && lv.avgCostKnown()) return new Cost("AVERAGE", lv.avgCost());
    if (lv.lastPurchaseCost() != null) return new Cost("LAST_PURCHASE", lv.lastPurchaseCost());
    return new Cost("UNKNOWN", BigDecimal.ZERO);
  }
}
