package app.galla.pricing;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.pricing.PriceResolver.Rule;
import app.galla.pricing.PriceRuleRepository.Stored;
import app.galla.pricing.PricingDtos.*;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultPriceRuleService implements PriceRuleService {
  private final PriceRuleRepository repo; private final AuditLog audit; private final Clock clock;
  DefaultPriceRuleService(PriceRuleRepository repo, AuditLog audit, Clock clock) { this.repo = repo; this.audit = audit; this.clock = clock; }
  private static ApiException invalid(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }
  private ZoneId zone(UUID t, UUID outlet) { return ZoneId.of(repo.outletTimezone(t, outlet).orElseThrow(() -> ApiException.notFound("Outlet"))); }
  private static String hhmm(LocalTime t) { return t.toString().substring(0, 5); }

  private RuleView view(Stored s, ZoneId zone, List<Stored> all) {
    var r = s.rule(); var now = clock.instant().atZone(zone).toLocalDateTime();
    return new RuleView(r.id(), r.name(), r.scope(), r.itemId(), r.variantId(), r.categoryId(), s.targetName(), new java.util.ArrayList<>(new TreeSet<>(r.weekdays())), hhmm(r.start()), hhmm(r.end()),
        r.validFrom() == null ? null : r.validFrom().toString(), r.validTo() == null ? null : r.validTo().toString(), new java.util.ArrayList<>(new TreeSet<>(r.orderTypes())), r.action(),
        r.price() == null ? null : r.price().setScale(2).toPlainString(), r.percentOff() == null ? null : r.percentOff().setScale(2).toPlainString(), r.percentMore() == null ? null : r.percentMore().setScale(2).toPlainString(), r.priority(), s.active(), s.active() && PriceResolver.inWindow(r, now),
        new java.util.ArrayList<>(r.tableIds()), new java.util.ArrayList<>(r.areaIds()), overlaps(s, all));
  }
  /** The other switched-on rules that can match the same lines at the same time, and which of the two wins. Empty for a switched-off rule. */
  private static RuleOverlap.Located located(Stored s) { return new RuleOverlap.Located(s.rule(), s.targetItemId(), s.targetCategoryId(), s.coveredTables()); }
  private static List<Overlap> overlaps(Stored s, List<Stored> all) {
    if (!s.active()) return List.of();
    return all.stream().filter(o -> o.active() && RuleOverlap.clash(located(s), located(o)))
        .map(o -> new Overlap(o.rule().name(), o.rule().scope(), RuleOverlap.winner(s.rule(), o.rule()))).sorted(java.util.Comparator.comparing(Overlap::name)).toList();
  }
  @Override public List<RuleView> rules(UUID t, UUID outlet) { var z = zone(t, outlet); var all = repo.rules(t, outlet); return all.stream().map(s -> view(s, z, all)).toList(); }

  /** Checks the body is coherent and points at things of this outlet; throws 422 or 404 otherwise. */
  private Rule build(UUID t, UUID outlet, UUID id, RuleBody in) {
    var scope = in.scopeType();
    UUID item = in.menuItemId(), variant = in.variantId(), category = in.categoryId();
    boolean oneTarget = switch (scope) { case "ITEM" -> item != null && variant == null && category == null; case "VARIANT" -> variant != null && item == null && category == null; default -> category != null && item == null && variant == null; };
    if (!oneTarget) throw invalid("RULE_TARGET_MISMATCH", "A " + scope.toLowerCase() + " rule needs exactly its own " + (scope.equals("VARIANT") ? "size" : scope.toLowerCase()) + " and nothing else");
    var override = "PRICE_OVERRIDE".equals(in.action()); var off = "PERCENT_OFF".equals(in.action()); var more = "PERCENT_MORE".equals(in.action());
    if (override && (in.price() == null || in.percentOff() != null || in.percentMore() != null)) throw invalid("RULE_ACTION_MISMATCH", "A fixed-price rule needs a price and no percent");
    if (off && (in.percentOff() == null || in.price() != null || in.percentMore() != null)) throw invalid("RULE_ACTION_MISMATCH", "A percent-off rule needs a percent and no price");
    if (more && (in.percentMore() == null || in.price() != null || in.percentOff() != null)) throw invalid("RULE_ACTION_MISMATCH", "A percent-extra rule needs a percent and no price");
    var percentText = off ? in.percentOff() : more ? in.percentMore() : null;
    var percent = percentText == null ? null : new BigDecimal(percentText);
    if (percent != null && (percent.signum() <= 0 || percent.compareTo(BigDecimal.valueOf(100)) > 0)) throw invalid("RULE_ACTION_MISMATCH", "The percent must be more than 0 and at most 100");
    if ("CATEGORY".equals(scope) && override) throw invalid("RULE_ACTION_MISMATCH", "A category rule can only change the price by a percent");
    var start = LocalTime.parse(in.startTime()); var end = LocalTime.parse(in.endTime());
    if (start.equals(end)) throw invalid("RULE_WINDOW_EMPTY", "The start and end time cannot be the same");
    var from = in.validFrom() == null ? null : LocalDate.parse(in.validFrom()); var to = in.validTo() == null ? null : LocalDate.parse(in.validTo());
    if (from != null && to != null && to.isBefore(from)) throw invalid("RULE_DATES_INVALID", "The last day cannot be before the first day");
    switch (scope) {
      case "ITEM" -> {
        if (!repo.itemInOutlet(t, outlet, item)) throw ApiException.notFound("Menu item");
        if (override && repo.itemHasSizes(t, item)) throw invalid("RULE_ITEM_HAS_SIZES", "This item has sizes, so one fixed price cannot fit. Make the rule for a size, or use a percent off");
      }
      case "VARIANT" -> { if (!repo.variantInOutlet(t, outlet, variant)) throw ApiException.notFound("Size"); }
      default -> { if (!repo.categoryInOutlet(t, outlet, category)) throw ApiException.notFound("Category"); }
    }
    Set<Integer> days = new TreeSet<>(in.weekdays()); Set<String> types = new TreeSet<>(in.orderTypes());
    Set<UUID> tables = new TreeSet<>(in.tableIds() == null ? List.of() : in.tableIds()); Set<UUID> areas = new TreeSet<>(in.areaIds() == null ? List.of() : in.areaIds());
    if (!tables.isEmpty() && repo.tablesInOutlet(t, outlet, tables) != tables.size()) throw ApiException.notFound("Table");
    if (!areas.isEmpty() && repo.areasInOutlet(t, outlet, areas) != areas.size()) throw ApiException.notFound("Area");
    if ((!tables.isEmpty() || !areas.isEmpty()) && !types.equals(Set.of("DINE_IN"))) throw invalid("RULE_TABLES_DINE_IN_ONLY", "A rule for certain tables or areas can only be for dine-in orders");
    return new Rule(id, in.name().trim(), scope, item, variant, category, days, start, end, from, to, types, in.action(), override ? new BigDecimal(in.price()).setScale(2) : null,
        off ? percent.setScale(2) : null, in.priority() == null ? 0 : in.priority(), more ? percent.setScale(2) : null, tables, areas);
  }
  private static java.util.Map<String, Object> data(UUID outlet, Rule r, boolean active) {
    var d = new LinkedHashMap<String, Object>(); d.put("outletId", outlet.toString()); d.put("name", r.name()); d.put("scope", r.scope()); d.put("action", r.action()); d.put("priority", r.priority()); d.put("active", active); d.put("tables", r.tableIds().size()); d.put("areas", r.areaIds().size()); return d;
  }

  @Override @Transactional public RuleView create(UUID t, UUID user, UUID outlet, RuleBody in) {
    var z = zone(t, outlet); var rule = build(t, outlet, null, in); var active = in.active() == null || in.active();
    var id = repo.insert(t, outlet, rule, active); repo.bumpMenuVersion(t, outlet);
    audit.record(AuditEvent.tenantUser(t, user, "PRICE_RULE_CREATED", "price_rule", id, data(outlet, rule, active)));
    return view(repo.rule(t, id).orElseThrow(), z, repo.rules(t, outlet));
  }
  @Override @Transactional public RuleView replace(UUID t, UUID user, UUID id, RuleBody in) {
    var outlet = repo.ruleOutlet(t, id).orElseThrow(() -> ApiException.notFound("Price rule")); var z = zone(t, outlet);
    var rule = build(t, outlet, id, in); var active = in.active() == null || in.active();
    repo.update(t, id, rule, active); repo.bumpMenuVersion(t, outlet);
    audit.record(AuditEvent.tenantUser(t, user, "PRICE_RULE_CHANGED", "price_rule", id, data(outlet, rule, active)));
    return view(repo.rule(t, id).orElseThrow(), z, repo.rules(t, outlet));
  }
  @Override @Transactional public void delete(UUID t, UUID user, UUID id) {
    var cur = repo.rule(t, id).orElseThrow(() -> ApiException.notFound("Price rule")); var outlet = repo.ruleOutlet(t, id).orElseThrow();
    repo.delete(t, id); repo.bumpMenuVersion(t, outlet);
    audit.record(AuditEvent.tenantUser(t, user, "PRICE_RULE_DELETED", "price_rule", id, data(outlet, cur.rule(), cur.active())));
  }
  @Override public PriceCheck check(UUID t, UUID outlet, UUID item, UUID variant, String orderType, UUID table, java.time.LocalDateTime at) {
    if (!Set.of("DINE_IN", "TAKEAWAY", "DELIVERY").contains(orderType)) throw invalid("ORDER_TYPE_INVALID", "Choose dine-in, takeaway or delivery");
    UUID area = null;
    if (table != null) {
      if (!"DINE_IN".equals(orderType)) throw invalid("TABLE_NEEDS_DINE_IN", "A table can only be chosen for a dine-in order");
      area = repo.tableArea(t, outlet, table).orElseThrow(() -> ApiException.notFound("Table"));
    }
    var z = zone(t, outlet);
    var it = repo.pricedItem(t, outlet, item).orElseThrow(() -> ApiException.notFound("Menu item"));
    BigDecimal list;
    if (variant != null) list = repo.variantPrice(t, item, variant).orElseThrow(() -> ApiException.notFound("Size"));
    else if (repo.itemHasSizes(t, item)) throw invalid("VARIANT_REQUIRED", "This item has sizes. Choose a size to test");
    else list = it.basePrice();
    var hit = PriceResolver.resolve(activeRules(t, outlet), z, at.atZone(z).toInstant(), orderType, table, area, item, variant, it.categoryId(), list);
    var name = it.name();
    return new PriceCheck(name, list.setScale(2).toPlainString(), hit.map(h -> h.price().setScale(2).toPlainString()).orElse(list.setScale(2).toPlainString()), hit.map(h -> h.rule().id()).orElse(null), hit.map(h -> h.rule().name()).orElse(null));
  }
  @Override public List<Rule> activeRules(UUID t, UUID outlet) { return repo.rules(t, outlet).stream().filter(Stored::active).map(Stored::rule).toList(); }
  @Override public List<PosPriceRule> posRules(UUID t, UUID outlet) {
    var z = zone(t, outlet); var now = clock.instant().atZone(z).toLocalDateTime();
    return repo.rules(t, outlet).stream().filter(Stored::active).map(s -> { var r = s.rule();
      return new PosPriceRule(r.id(), r.name(), r.scope(), r.itemId(), r.variantId(), r.categoryId(), new java.util.ArrayList<>(new TreeSet<>(r.orderTypes())), r.action(), r.price() == null ? null : r.price().setScale(2).toPlainString(),
          r.percentOff() == null ? null : r.percentOff().setScale(2).toPlainString(), r.percentMore() == null ? null : r.percentMore().setScale(2).toPlainString(), new java.util.ArrayList<>(r.tableIds()), new java.util.ArrayList<>(r.areaIds()), PriceResolver.inWindow(r, now)); }).toList();
  }
}
