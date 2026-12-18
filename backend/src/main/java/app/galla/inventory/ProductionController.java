package app.galla.inventory;

import app.galla.inventory.StockOpsDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Prep items (made in the kitchen from raw items): their recipes and the batches cooked. */
@RestController @RequestMapping("/api/v1/inventory")
class ProductionController {
  private static final String READ = "hasAnyRole('OWNER','MANAGER','INVENTORY','ACCOUNTANT')", WRITE = "hasAnyRole('OWNER','MANAGER','INVENTORY')";
  private final ProductionService svc;
  ProductionController(ProductionService svc) { this.svc = svc; }
  private static UUID t() { return CurrentUser.get().tenantId(); }
  private static UUID u() { return CurrentUser.get().userId(); }

  @PreAuthorize(READ) @GetMapping("/prep-items") List<PrepItemView> prepItems() { return svc.prepItems(t()); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PutMapping("/prep-items/{id}/recipe") PrepItemView saveRecipe(@PathVariable UUID id, @Valid @RequestBody PrepRecipeIn in) { return svc.saveRecipe(t(), u(), id, in); }
  @PreAuthorize(READ) @GetMapping("/production") List<ProductionRow> runs(@RequestParam UUID outletId) { return svc.runs(t(), outletId); }
  @RequiresActiveSubscription @PreAuthorize(WRITE) @PostMapping("/production") @ResponseStatus(HttpStatus.CREATED) ProductionRow produce(@Valid @RequestBody ProduceIn in) { return svc.produce(t(), u(), in); }
}
