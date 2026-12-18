package app.galla.inventory;

import app.galla.inventory.StockOpsDtos.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Storage port for prep-item recipes (shared by all outlets) and production runs. Stock itself moves through the ledger (InventoryRepository). */
public interface ProductionRepository {
  record PrepRecipe(UUID id, BigDecimal yieldBase, Instant from) {}
  /** Active prep items of the restaurant, each with the recipe in force now (yield 0 and no lines when none). */
  List<PrepItemView> prepItems(UUID tenant);
  Optional<PrepRecipe> current(UUID tenant, UUID prepItem);
  List<PrepLineView> lines(UUID recipe);
  boolean isPrepItem(UUID tenant, UUID item);
  int nextVersion(UUID prepItem);
  UUID insertDraft(UUID tenant, UUID prepItem, int version, Instant from, BigDecimal yieldBase, UUID by);
  void insertLine(UUID recipe, int lineNo, UUID item, BigDecimal quantity, String unit, BigDecimal quantityBase);
  void activate(UUID recipe);
  void endDate(UUID recipe, Instant at);
  void insertRun(UUID id, UUID tenant, UUID outlet, String number, UUID prepItem, UUID recipe, BigDecimal batches, BigDecimal output, Instant at, LocalDate businessDate, UUID by);
  List<ProductionRow> runs(UUID tenant, UUID outlet, int limit);
  Optional<ProductionRow> run(UUID tenant, UUID id);
}
