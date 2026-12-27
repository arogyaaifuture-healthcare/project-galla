package app.galla.catalog;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.UUID;
public final class CatalogDtos {
  private CatalogDtos() {}
  private static final String MONEY = "^\\d{1,8}(\\.\\d{1,2})?$";
  /** Both null = no tax / no station. Always a full replacement, so the screen sends what it shows. */
  public record AssignIn(UUID taxProfileId, UUID stationId) {}
  public record ComboPartIn(@NotNull UUID itemId, UUID variantId, @NotBlank @Pattern(regexp = "^\\d{1,6}(\\.\\d{1,3})?$", message = "Quantity must be a number with at most 3 decimals") String quantity) {}
  public record ComboIn(@NotEmpty @Size(max = 30) List<@jakarta.validation.Valid ComboPartIn> parts) {}
  public record ComboPartView(UUID itemId, String name, UUID variantId, String variantName, String quantity, String listPrice) {}
  public record ComboView(UUID itemId, boolean combo, String price, List<ComboPartView> parts, String partsListTotal) {}
  public record PackagingIn(@NotBlank @Pattern(regexp = MONEY, message = "Price must have at most 2 decimals") String packagingCharge) {}
  public record BarcodeIn(@Pattern(regexp = "^$|^[0-9A-Za-z-]{4,32}$", message = "Barcode must be 4 to 32 letters, digits or dashes") String barcode) {}
  public record BarcodeView(UUID itemId, String barcode) {}
  public record PackagingView(UUID itemId, String packagingCharge) {}
  public record AssignView(UUID itemId, UUID taxProfileId, UUID stationId) {}

  public record VariantIn(@NotBlank @Size(max = 40) String name, @NotBlank @Pattern(regexp = MONEY, message = "Price must have at most 2 decimals") String price) {}
  public record VariantPatch(@Size(min = 1, max = 40) String name, @Pattern(regexp = MONEY, message = "Price must have at most 2 decimals") String price, Boolean active) {}
  public record VariantView(UUID id, String name, String price, boolean active) {}

  public record GroupIn(@NotNull UUID outletId, @NotBlank @Size(max = 60) String name, @Min(0) @Max(20) Integer minSelect, @Min(1) @Max(20) Integer maxSelect) {}
  public record GroupPatch(@Size(min = 1, max = 60) String name, @Min(0) @Max(20) Integer minSelect, @Min(1) @Max(20) Integer maxSelect, Boolean active) {}
  public record ModifierIn(@NotBlank @Size(max = 60) String name, @Pattern(regexp = MONEY, message = "Price must have at most 2 decimals") String price) {}
  public record ModifierPatch(@Size(min = 1, max = 60) String name, @Pattern(regexp = MONEY, message = "Price must have at most 2 decimals") String price, Boolean active) {}
  public record ModifierView(UUID id, String name, String price, boolean active) {}
  public record GroupView(UUID id, String name, int minSelect, int maxSelect, boolean active, List<ModifierView> modifiers) {}
  public record ItemGroupsIn(@NotNull @Size(max = 20) List<UUID> groupIds) {}

  /** {@code servedNow} is false for a category outside its menu time; {@code servedDuring} says when it is served (null when served all day). */
  public record PosCategory(UUID id, String name, boolean servedNow, String servedDuring) {}
  public record PosItem(UUID id, UUID categoryId, String name, String shortCode, String basePrice, String foodType, boolean available, UUID taxProfileId, UUID stationId, List<VariantView> variants, List<UUID> groupIds,
      /** How many times this item was ordered in the last 30 days; the order screen uses it for its Popular view and Most Ordered badge. */ int soldRecently, String itemKind, String packagingCharge, String barcode, String description) {}
  /** Everything the order screen needs in one response; etag changes whenever any of it changes. */
  public record PosCatalog(String etag, List<PosCategory> categories, List<PosItem> items, List<GroupView> groups, List<app.galla.pricing.PricingDtos.PosPriceRule> priceRules) {}

  public record ImportIn(@NotBlank @Size(max = 600_000) String csv, boolean dryRun) {}
  public record RowError(int row, String message) {}
  public record ImportResult(boolean dryRun, int rows, int created, List<RowError> errors) {}
}
