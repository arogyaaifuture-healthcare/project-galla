package app.galla.inventory;

import app.galla.inventory.StockOpsDtos.FoodCostRow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Read-mostly storage port for food cost and low-stock alerts. */
interface StockInsightsRepository {
  record LowItem(String name, String unit, BigDecimal onHand, BigDecimal reorder) {}
  record AlertOutlet(UUID tenant, UUID outlet, String name, List<String> recipients) {}
  record Settings(boolean enabled, List<String> recipients) {}
  List<FoodCostRow> foodCost(UUID tenant, UUID outlet);
  record Sale(UUID itemId, UUID variantId, String name, java.math.BigDecimal price, java.math.BigDecimal quantity, java.math.BigDecimal revenue) {}
  /** Paid portions and sales per dish (and variant) for the business dates from..to; dishes with no sales come back with zero. */
  List<Sale> salesByDish(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  List<LowItem> lowItems(UUID tenant, UUID outlet);
  /** Latest supplier price against the purchase before it, for ingredients whose latest purchase was at or after {@code since} and cost more. {@code lookback} bounds how far back the earlier purchase may be. */
  record PricePoint(UUID itemId, String name, String unit, BigDecimal previous, BigDecimal latest, LocalDate on) {}
  List<PricePoint> priceRises(UUID tenant, UUID outlet, java.time.Instant lookback, java.time.Instant since);
  /** Names of dishes (with an active recipe) that use each of the given ingredients. */
  record DishUse(UUID itemId, String dish) {}
  List<DishUse> dishesUsing(UUID tenant, UUID outlet, List<UUID> itemIds);
  /** Stock movement totals per ingredient: opening before {@code from}, then each kind of movement between the dates, and the closing figure. */
  record Flow(UUID itemId, String name, String unit, BigDecimal opening, BigDecimal bought, BigDecimal transfersIn, BigDecimal transfersOut, BigDecimal used, BigDecimal wasted, BigDecimal found, BigDecimal closing, BigDecimal foundValue) {}
  List<Flow> flows(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  Settings settings(UUID tenant, UUID outlet);
  void saveSettings(UUID tenant, UUID outlet, boolean enabled, List<String> recipients);
  List<AlertOutlet> alertOutlets();
  String outletName(UUID tenant, UUID outlet);
  /** Value (rupees, positive) of ledger lines of the given kinds on one business date. */
  BigDecimal movementValue(UUID tenant, UUID outlet, LocalDate date, List<String> kinds);
}
