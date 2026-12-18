package app.galla.inventory;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class RecipeDtos {
  private RecipeDtos() {}
  public record RecipeLineIn(@NotNull UUID stockItemId, @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 10, fraction = 4) BigDecimal quantity, @NotBlank String unit,
      @DecimalMin("0") @DecimalMax("99.99") @Digits(integer = 2, fraction = 2) BigDecimal wastagePercent) {}
  public record RecipeIn(@Size(max = 40) List<@Valid RecipeLineIn> lines, Boolean inheritItemRecipe,
      @DecimalMin(value = "0", inclusive = false) @DecimalMax("100") @Digits(integer = 4, fraction = 4) BigDecimal portionFactor, @Size(max = 300) String note) {}
  public record RecipeLineView(UUID stockItemId, String itemName, String baseUnit, String unit, BigDecimal quantity, BigDecimal quantityBase, BigDecimal wastagePercent, BigDecimal grossBase, BigDecimal avgCost, boolean avgCostKnown, BigDecimal cost) {}
  /** {@code cost} is per portion at today's average prices; {@code foodCostPercent} is cost against the menu price. */
  public record RecipeView(String targetType, UUID targetId, String name, Integer version, boolean inheritItemRecipe, BigDecimal portionFactor, String note, List<RecipeLineView> lines,
      BigDecimal cost, boolean costComplete, BigDecimal price, BigDecimal foodCostPercent, Instant effectiveFrom) {}
  public record RecipeTarget(String targetType, UUID targetId, UUID menuItemId, String name, String parentName, String categoryName, BigDecimal price, boolean hasRecipe, boolean inherits, int ingredients) {}
  public record NoRecipeRow(UUID menuItemId, UUID variantId, String name, String reason, BigDecimal units, BigDecimal salesAmount, Instant lastSold) {}
  public record NoRecipeReport(LocalDate from, LocalDate to, BigDecimal coveragePercent, List<NoRecipeRow> rows) {}
  public record ConsumptionRetryOut(int processed) {}
}
