package app.galla.pricing;
import app.galla.pricing.PriceResolver.Rule;
import app.galla.pricing.PricingDtos.*;
import java.util.List;
import java.util.UUID;

public interface PriceRuleService {
  List<RuleView> rules(UUID tenant, UUID outlet);
  RuleView create(UUID tenant, UUID user, UUID outlet, RuleBody in);
  RuleView replace(UUID tenant, UUID user, UUID id, RuleBody in);
  void delete(UUID tenant, UUID user, UUID id);
  /** Active rules only, in the form the resolver uses. */
  List<Rule> activeRules(UUID tenant, UUID outlet);
  List<PosPriceRule> posRules(UUID tenant, UUID outlet);
  /** The price an item (and size, if it has sizes) would get for this kind of order (at this table, if given) at this local date and time in the outlet. Nothing is stored. */
  PriceCheck check(UUID tenant, UUID outlet, UUID item, UUID variant, String orderType, UUID table, java.time.LocalDateTime at);
}
