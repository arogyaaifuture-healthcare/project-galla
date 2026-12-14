package app.galla.inventory;

import app.galla.inventory.RecipeDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Recipes and the "what has no recipe" report (plan section 26.5). */
@RestController @RequestMapping("/api/v1/inventory")
class RecipeController {
  private static final String READ = "hasAnyRole('OWNER','MANAGER','INVENTORY','ACCOUNTANT')", WRITE = "hasAnyRole('OWNER','MANAGER','INVENTORY')";
  private final RecipeService recipes; private final ConsumptionService consumption;
  RecipeController(RecipeService recipes, ConsumptionService consumption) { this.recipes = recipes; this.consumption = consumption; }
  private static UUID t() { return CurrentUser.get().tenantId(); }
  private static UUID u() { return CurrentUser.get().userId(); }

  @PreAuthorize(READ) @GetMapping("/recipes") List<RecipeTarget> targets(@RequestParam UUID outletId) { return recipes.targets(t(), outletId); }
  @PreAuthorize(READ) @GetMapping("/recipes/{type}/{id}") RecipeView view(@PathVariable String type, @PathVariable UUID id, @RequestParam UUID outletId) { return recipes.view(t(), outletId, type, id); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PutMapping("/recipes/{type}/{id}")
  RecipeView save(@PathVariable String type, @PathVariable UUID id, @RequestParam UUID outletId, @Valid @RequestBody RecipeIn in) { return recipes.save(t(), u(), outletId, type, id, in); }
  @PreAuthorize(READ) @GetMapping("/recipes/no-recipe")
  NoRecipeReport noRecipe(@RequestParam UUID outletId, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) { return consumption.noRecipe(t(), outletId, from, to); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PostMapping("/consumption/retry") ConsumptionRetryOut retry(@RequestParam UUID outletId) { return new ConsumptionRetryOut(consumption.retryMissing(t(), outletId)); }
}
