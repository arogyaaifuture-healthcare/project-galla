package app.galla.inventory;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Stock counts and stock reports (plan sections 26.9 and 26.10). */
public final class CountDtos {
  private CountDtos() {}
  public record CountIn(@NotNull UUID outletId, @NotNull @Pattern(regexp = "FULL|CATEGORY|SELECTED") String scope, UUID categoryId, @Size(max = 500) List<UUID> itemIds, boolean blind) {}
  /** {@code quantity} null clears the line. {@code unit} defaults to the item's base unit. */
  public record CountLineIn(@NotNull UUID stockItemId, @DecimalMin("0") @Digits(integer = 10, fraction = 4) BigDecimal quantity, String unit, @Size(max = 200) String note) {}
  public record CountLinesIn(@NotEmpty @Size(max = 500) List<@Valid CountLineIn> lines) {}
  public record CountLineView(UUID stockItemId, String itemName, String baseUnit, String categoryName, BigDecimal systemQty, BigDecimal avgCost, BigDecimal countedQty, BigDecimal varianceQty, BigDecimal varianceValue, BigDecimal movedSinceFreeze, String note) {}
  public record CountRow(UUID id, String number, String status, String scope, boolean blind, Instant startedAt, int items, int counted, BigDecimal varianceValue) {}
  public record CountView(UUID id, UUID outletId, String number, String status, String scope, boolean blind, Instant startedAt, Instant submittedAt, Instant approvedAt, int items, int counted, BigDecimal varianceValue, List<CountLineView> lines) {}

  public record WastageRow(String reasonCode, String itemName, String baseUnit, BigDecimal quantity, BigDecimal value) {}
  public record PurchaseRow(String grnNumber, String vendorName, String invoiceNumber, java.time.LocalDate invoiceDate, String status, BigDecimal subtotal, BigDecimal tax, BigDecimal total) {}
  public record ConsumptionRow(String itemName, String baseUnit, BigDecimal quantity, BigDecimal value) {}
  public record DeadStockRow(String itemName, String baseUnit, BigDecimal onHand, BigDecimal value, Instant lastOutflow) {}
}
