package app.galla.inventory;

import app.galla.inventory.RecipeDtos.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Storage port for recipes. RecipeTarget types: MENU_ITEM, VARIANT, MODIFIER. */
public interface RecipeRepository {
  record Row(UUID id, int version, boolean inherit, BigDecimal portionFactor, String note, Instant from, Instant to) {}
  record Line(UUID stockItemId, String itemName, String baseUnit, String itemKind, boolean tracked, String unit, BigDecimal quantity, BigDecimal quantityBase, BigDecimal wastagePercent, BigDecimal avgCost, boolean avgCostKnown) {}
  record TargetFacts(String name, String parentName, UUID menuItemId, BigDecimal price) {}

  Optional<TargetFacts> target(UUID tenant, UUID outlet, String type, UUID id);
  List<RecipeTarget> targets(UUID tenant, UUID outlet);
  /** The recipe in force now (not end-dated). */
  Optional<Row> current(UUID tenant, UUID outlet, String type, UUID id);
  /** The recipe that was in force at {@code at}, including ones since replaced. */
  Optional<Row> effective(UUID tenant, UUID outlet, String type, UUID id, Instant at);
  List<Line> lines(UUID recipeId, UUID outlet);
  int nextVersion(String type, UUID id);
  UUID insertDraft(UUID tenant, UUID outlet, String type, UUID id, int version, Instant from, boolean inherit, BigDecimal portionFactor, String note, UUID by);
  void insertLine(UUID recipe, int lineNo, UUID item, BigDecimal quantity, String unit, BigDecimal quantityBase, BigDecimal wastage);
  void activate(UUID recipe);
  void endDate(UUID recipe, Instant at);
  boolean outletHasRecipes(UUID outlet);
  List<NoRecipeRow> noRecipe(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  BigDecimal coveragePercent(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
}
