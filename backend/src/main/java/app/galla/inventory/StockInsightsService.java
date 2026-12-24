package app.galla.inventory;

import app.galla.inventory.StockAlertDtos.*;
import app.galla.inventory.StockOpsDtos.*;
import java.util.List;
import java.util.UUID;

interface StockInsightsService {
  List<FoodCostRow> foodCost(UUID tenant, UUID outlet);
  /** Profit per dish over the last {@code days} business days (1 to 365), grouped into stars, workhorses, puzzles and dogs. */
  MenuProfitReport menuProfit(UUID tenant, UUID outlet, int days);
  /** Ingredients whose latest purchase price rose (with the dishes that use them) and dishes whose margin is under {@code minMargin} percent. */
  PriceAlertReport priceAlerts(UUID tenant, UUID outlet, int days, int minMargin);
  /** Per ingredient: opening, bought, transfers, used, wasted, found by counts, closing, and what the counts could not explain. */
  VarianceReport variance(UUID tenant, UUID outlet, java.time.LocalDate from, java.time.LocalDate to);
  LowStockSettingsView lowSettings(UUID tenant, UUID outlet);
  LowStockSettingsView saveLowSettings(UUID tenant, UUID user, UUID outlet, LowStockSettingsIn in);
  LowStockSendOut sendLowNow(UUID tenant, UUID user, UUID outlet);
  /** Scheduled run: one email per outlet per business day, only when something is low. Returns emails queued. */
  int sendDueLowStock();
}
