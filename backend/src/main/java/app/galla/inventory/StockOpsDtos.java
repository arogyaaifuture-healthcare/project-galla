package app.galla.inventory;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Request and answer shapes for transfers between outlets, prep-item production, stock CSV import, food cost and the low-stock alert. Record names are unique across the app (OpenAPI uses them). */
public final class StockOpsDtos {
  private StockOpsDtos() {}

  // ---- transfers between outlets
  public record XferLineIn(@NotNull UUID stockItemId, @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 10, fraction = 4) BigDecimal quantity, @NotBlank String unit) {}
  public record XferIn(@NotNull UUID fromOutletId, @NotNull UUID toOutletId, @Size(max = 300) String note, @NotEmpty @Size(max = 200) List<@Valid XferLineIn> lines) {}
  /** Quantity that really arrived, per item. Items left out arrived in full. {@code reasons} says why an item fell short: DAMAGED, MISSING or OTHER. */
  public record XferArrivedIn(@NotNull UUID stockItemId, @NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 4) BigDecimal quantity, @NotBlank String unit) {}
  public record XferReceiveIn(@Size(max = 200) List<@Valid XferArrivedIn> arrived, @Size(max = 200) java.util.Map<UUID, String> reasons) {}
  public record XferLineView(UUID stockItemId, String itemName, String baseUnit, BigDecimal qtySent, BigDecimal unitCost, BigDecimal qtyReceived, BigDecimal value, String shortfallReason) {}
  public record XferRow(UUID id, String number, String status, UUID fromOutletId, String fromOutletName, UUID toOutletId, String toOutletName, int lines, Instant createdAt, Instant sentAt, Instant receivedAt) {}
  public record XferView(UUID id, String number, String status, UUID fromOutletId, String fromOutletName, UUID toOutletId, String toOutletName, String note, Instant createdAt, Instant sentAt, Instant receivedAt, List<XferLineView> lines) {}

  // ---- prep items (gravy base, dough ...) made from raw items
  public record PrepLineIn(@NotNull UUID stockItemId, @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 10, fraction = 4) BigDecimal quantity, @NotBlank String unit) {}
  public record PrepRecipeIn(@NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 10, fraction = 4) BigDecimal yieldQuantity, @NotBlank String yieldUnit,
      @NotEmpty @Size(max = 40) List<@Valid PrepLineIn> lines) {}
  public record PrepLineView(UUID stockItemId, String itemName, String baseUnit, BigDecimal quantityBase) {}
  /** One prep item with the recipe for ONE batch (null recipe = none yet). */
  public record PrepItemView(UUID id, String name, String baseUnit, BigDecimal yieldBase, List<PrepLineView> lines) {}
  public record ProduceIn(@NotNull UUID outletId, @NotNull UUID prepItemId, @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 6, fraction = 3) BigDecimal batches,
      @DecimalMin(value = "0", inclusive = false) @Digits(integer = 10, fraction = 4) BigDecimal actualOutput, String actualUnit) {}
  public record ProductionRow(UUID id, String number, UUID prepItemId, String itemName, String baseUnit, BigDecimal batches, BigDecimal outputBase, BigDecimal cost, Instant producedAt) {}

  // ---- CSV import of stock items, opening stock and recipes
  public record StockImportIn(@NotBlank @Size(max = 600_000) String csv, boolean dryRun) {}
  public record StockImportError(int row, String message) {}
  public record StockImportResult(boolean dryRun, int rows, int created, List<StockImportError> errors) {}

  // ---- food cost and the low-stock alert
  /** Cost of one portion at today's average prices against the menu price. {@code foodCostPercent} is null when there is no price. */
  public record FoodCostRow(String targetType, UUID targetId, String name, String parentName, BigDecimal price, BigDecimal cost, boolean costComplete, BigDecimal foodCostPercent) {}
  public record LowStockSettingsView(boolean enabled, List<String> recipients) {}
  public record LowStockSettingsIn(boolean enabled, @Size(max = 10) List<@Email @Size(max = 120) String> recipients) {}
  public record LowStockSendOut(int emailsQueued, int lowItems, LocalDate businessDate) {}
  /** One dish in the menu-profit report. group: STAR, WORKHORSE, PUZZLE, DOG, COST_UNKNOWN, NO_SALES or TOO_FEW (not enough data to group). */
  public record MenuProfitRow(String targetType, UUID targetId, String name, BigDecimal price, BigDecimal cost, BigDecimal margin, BigDecimal quantity,
                              BigDecimal revenue, BigDecimal profit, String group, String advice, BigDecimal suggestedPrice, boolean sellsBelowCost) {}
  public record MenuProfitReport(LocalDate from, LocalDate to, int days, boolean enoughData, BigDecimal averageMargin, List<MenuProfitRow> rows) {}
}
