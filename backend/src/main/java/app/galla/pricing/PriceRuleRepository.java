package app.galla.pricing;
import app.galla.pricing.PriceResolver.Rule;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Port for time-based price rules. Tenant-scoped. */
public interface PriceRuleRepository {
  /** A rule row with the name of what it points at; {@code rule.id} is null before it is saved. */
  /** {@code targetItemId} and {@code targetCategoryId} are the item and category the rule ends up touching, which is how an item rule is compared with a category rule. */
  record Stored(Rule rule, boolean active, String targetName, UUID targetItemId, UUID targetCategoryId, java.util.Set<UUID> coveredTables) {}
  Optional<String> outletTimezone(UUID tenant, UUID outlet);
  Optional<UUID> ruleOutlet(UUID tenant, UUID rule);
  boolean itemInOutlet(UUID tenant, UUID outlet, UUID item);
  boolean itemHasSizes(UUID tenant, UUID item);
  /** How many of these tables / areas belong to the outlet (so an id from another restaurant is caught). */
  int tablesInOutlet(UUID tenant, UUID outlet, java.util.Collection<UUID> tables);
  int areasInOutlet(UUID tenant, UUID outlet, java.util.Collection<UUID> areas);
  /** The area of a table of the outlet; empty when the table is not the outlet's. */
  Optional<UUID> tableArea(UUID tenant, UUID outlet, UUID table);
  record Priced(String name, UUID categoryId, java.math.BigDecimal basePrice) {}
  Optional<Priced> pricedItem(UUID tenant, UUID outlet, UUID item);
  Optional<java.math.BigDecimal> variantPrice(UUID tenant, UUID item, UUID variant);
  boolean variantInOutlet(UUID tenant, UUID outlet, UUID variant);
  boolean categoryInOutlet(UUID tenant, UUID outlet, UUID category);
  List<Stored> rules(UUID tenant, UUID outlet);
  Optional<Stored> rule(UUID tenant, UUID id);
  UUID insert(UUID tenant, UUID outlet, Rule rule, boolean active);
  void update(UUID tenant, UUID id, Rule rule, boolean active);
  void delete(UUID tenant, UUID id);
  /** The order screen's menu snapshot changes with the rules, so its version moves in the same transaction. */
  void bumpMenuVersion(UUID tenant, UUID outlet);
}
