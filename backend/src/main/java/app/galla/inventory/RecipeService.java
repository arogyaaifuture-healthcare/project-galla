package app.galla.inventory;

import app.galla.inventory.RecipeDtos.*;
import java.util.List;
import java.util.UUID;

public interface RecipeService {
  List<RecipeTarget> targets(UUID tenant, UUID outlet);
  RecipeView view(UUID tenant, UUID outlet, String type, UUID id);
  /** Saves a new version and retires the old one. An empty recipe with no inheritance just retires it. */
  RecipeView save(UUID tenant, UUID user, UUID outlet, String type, UUID id, RecipeIn in);
}
