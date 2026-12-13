package app.galla.inventory;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class InventoryDtos {
  private InventoryDtos() {}
  public record UnitView(String code, String name, String family, BigDecimal factorToBase, String baseCode) {}

  public record CategoryIn(@NotBlank @Size(max = 60) String name, @Min(0) @Max(100000) Integer sortOrder) {}
  public record CategoryPatch(@Size(max = 60) String name, @Min(0) @Max(100000) Integer sortOrder, Boolean active) {}
  public record CategoryView(UUID id, String name, int sortOrder, boolean active) {}

  public record VendorIn(@NotBlank @Size(max = 100) String name, @Size(max = 100) String contactPerson, @Size(max = 30) String phone, @Size(max = 120) String email, @Size(max = 300) String address,
      @Size(max = 20) String gstin, @Min(0) @Max(365) Integer paymentTermsDays, @Size(max = 300) String notes) {}
  public record VendorPatch(@Size(max = 100) String name, @Size(max = 100) String contactPerson, @Size(max = 30) String phone, @Size(max = 120) String email, @Size(max = 300) String address,
      @Size(max = 20) String gstin, @Min(0) @Max(365) Integer paymentTermsDays, @Size(max = 300) String notes, Boolean active) {}
  public record VendorView(UUID id, String name, String contactPerson, String phone, String email, String address, String gstin, int paymentTermsDays, String notes, boolean active) {}

  public record ItemIn(@NotBlank @Size(max = 80) String name, @Size(max = 40) String sku, @Size(max = 40) String barcode, UUID categoryId,
      @Pattern(regexp = "RAW|PREP|RETAIL") String itemKind, @NotBlank @Pattern(regexp = "g|ml|pcs") String baseUnit, @NotBlank String purchaseUnit,
      @DecimalMin(value = "0.000001", message = "Base units in one purchase unit must be above zero") @Digits(integer = 12, fraction = 6) BigDecimal purchaseToBase,
      UUID vendorId, @DecimalMin("0") @Digits(integer = 10, fraction = 4) BigDecimal reorderLevel, @DecimalMin("0") @Digits(integer = 10, fraction = 4) BigDecimal parLevel, Boolean trackStock, @Size(max = 300) String notes) {}
  public record ItemPatch(@Size(max = 80) String name, @Size(max = 40) String sku, @Size(max = 40) String barcode, UUID categoryId, UUID vendorId,
      @DecimalMin("0") @Digits(integer = 10, fraction = 4) BigDecimal reorderLevel, @DecimalMin("0") @Digits(integer = 10, fraction = 4) BigDecimal parLevel, Boolean trackStock, Boolean active, @Size(max = 300) String notes) {}
  /** One stock item with the quantity at one outlet. Quantities are in the base unit (g, ml or pcs). */
  public record StockRow(UUID id, String name, String sku, String barcode, UUID categoryId, String categoryName, String itemKind, String baseUnit, String purchaseUnit, BigDecimal purchaseToBase,
      UUID vendorId, String vendorName, BigDecimal onHand, BigDecimal avgCost, boolean avgCostKnown, BigDecimal value, BigDecimal reorderLevel, BigDecimal parLevel, boolean low, boolean negative,
      boolean trackStock, boolean active, String notes) {}

  public record OpeningIn(@NotNull UUID outletId, @NotNull UUID stockItemId, @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 10, fraction = 4) BigDecimal quantity, @NotBlank String unit,
      @NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 4) BigDecimal unitPrice) {}
  public record WastageIn(@NotNull UUID outletId, @NotNull UUID stockItemId, @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 10, fraction = 4) BigDecimal quantity, @NotBlank String unit,
      @NotBlank @Pattern(regexp = "SPOILAGE|EXPIRED|SPILL|DAMAGED|RETURNED_BY_CUSTOMER|STAFF_MEAL|TRANSIT_LOSS|THEFT_SUSPECTED|OTHER") String reasonCode, @Size(max = 300) String note) {}
  /** Positive quantity adds found stock; negative removes stock. */
  public record AdjustIn(@NotNull UUID outletId, @NotNull UUID stockItemId, @NotNull @Digits(integer = 10, fraction = 4) BigDecimal quantity, @NotBlank String unit,
      @NotBlank @Pattern(regexp = "DATA_ENTRY_CORRECTION|FOUND_STOCK|DAMAGED|OTHER") String reasonCode, @Size(max = 300) String note) {}
  public record AdjustmentView(UUID id, String number, String kind, UUID stockItemId, String itemName, String baseUnit, BigDecimal quantity, String reasonCode, String note, BigDecimal value, Instant createdAt) {}
  public record MovementView(UUID id, String kind, BigDecimal quantity, BigDecimal unitCost, String costBasis, BigDecimal lineValue, Instant occurredAt, LocalDate businessDate, String reasonCode, String note) {}

  public record SettingsIn(@NotNull @Pattern(regexp = "ALLOW|BLOCK_MANUAL") String negativeStockPolicy, @NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal wastageApprovalThreshold) {}
  public record SettingsView(String negativeStockPolicy, BigDecimal wastageApprovalThreshold) {}
  public record Summary(int items, int lowStock, int negative, BigDecimal value, List<StockRow> low) {}
}
