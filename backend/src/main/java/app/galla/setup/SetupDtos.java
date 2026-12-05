package app.galla.setup;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.UUID;
public final class SetupDtos {
  private SetupDtos() {}
  private static final String MONEY = "^\\d{1,10}(\\.\\d{1,2})?$";
  private static final String RATE = "^\\d{1,3}(\\.\\d{1,3})?$";
  public record TaxComponentIn(@NotBlank @Size(max = 40) String name, @NotBlank @Pattern(regexp = RATE, message = "Rate must be a percentage like 2.5") String ratePercent) {}
  public record TaxProfileIn(@NotBlank @Size(max = 80) String name, @NotEmpty @Size(max = 6) List<@Valid TaxComponentIn> components) {}
  public record TaxProfilePatch(@Size(min = 1, max = 80) String name, @Size(min = 1, max = 6) List<@Valid TaxComponentIn> components, Boolean active) {}
  public record TaxComponentView(String name, String ratePercent) {}
  public record TaxProfileView(UUID id, String name, boolean active, String totalRatePercent, List<TaxComponentView> components) {}

  private static final String PCT = "^(100(\\.0{1,2})?|\\d{1,2}(\\.\\d{1,2})?)$";
  /** How bills are calculated for this outlet. Bills already made keep the settings they were made with. */
  public record BillingSettings(@NotNull Boolean pricesIncludeTax, @NotNull @Pattern(regexp = "NONE|NEAREST_1") String roundOffMode,
      @NotNull @Pattern(regexp = PCT, message = "Service charge must be between 0 and 100") String serviceChargePercent, UUID serviceChargeTaxProfileId,
      @NotNull @Pattern(regexp = PCT, message = "Cashier discount limit must be between 0 and 100") String cashierDiscountLimitPercent,
      // Everyday-billing switches (plan 25). Owner only. On a save, null means "leave as it is"; a read always returns every value.
      @Pattern(regexp = "NONE|FLAT_PER_ORDER|PER_ITEM") String packagingMode,
      @Pattern(regexp = MONEY, message = "Enter the packaging charge as an amount like 10 or 12.50") String packagingFlatCharge,
      List<@Pattern(regexp = "DINE_IN|TAKEAWAY|DELIVERY") String> packagingOrderTypes, UUID packagingTaxProfileId,
      @Pattern(regexp = "ZERO_TAX|TAX_ON_LIST_PRICE") String ncTaxMode, Boolean openItemsEnabled,
      @Pattern(regexp = MONEY, message = "Enter the open item price limit as an amount like 500") String openItemMaxPrice,
      Boolean tipsEnabled, Boolean shiftsRequired, Boolean creditSalesEnabled) {}

  public record StationIn(@NotNull UUID outletId, @NotBlank @Size(max = 60) String name) {}
  public record StationPatch(@Size(min = 1, max = 60) String name, Boolean active) {}
  public record StationView(UUID id, String name, boolean active) {}

  public record AreaIn(@NotNull UUID outletId, @NotBlank @Size(max = 60) String name, @Min(0) @Max(100000) Integer sortOrder) {}
  public record AreaPatch(@Size(min = 1, max = 60) String name, @Min(0) @Max(100000) Integer sortOrder, Boolean active) {}
  public record AreaView(UUID id, String name, int sortOrder, boolean active) {}
  public record TableIn(@NotNull UUID outletId, @NotNull UUID areaId, @NotBlank @Size(max = 30) String name, @Min(1) @Max(100) Integer capacity, @Min(0) @Max(100000) Integer sortOrder) {}
  public record TablePatch(@Size(min = 1, max = 30) String name, @Min(1) @Max(100) Integer capacity, UUID areaId, @Min(0) @Max(100000) Integer sortOrder, Boolean active) {}
  /** status is derived from the open order on the table: FREE, OCCUPIED (running order) or BILL_PENDING (bill generated, unpaid). */
  public record TableView(UUID id, UUID areaId, String name, int capacity, int sortOrder, boolean active, String status, UUID orderId) {}
}
