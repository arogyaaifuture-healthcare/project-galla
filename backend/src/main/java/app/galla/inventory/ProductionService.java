package app.galla.inventory;

import app.galla.inventory.StockOpsDtos.*;
import java.util.List;
import java.util.UUID;

/** Making a prep item (gravy base, dough ...) from raw items: save its recipe once, then record each cooking batch. */
public interface ProductionService {
  List<PrepItemView> prepItems(UUID tenant);
  PrepItemView saveRecipe(UUID tenant, UUID user, UUID prepItem, PrepRecipeIn in);
  ProductionRow produce(UUID tenant, UUID user, ProduceIn in);
  List<ProductionRow> runs(UUID tenant, UUID outlet);
}
