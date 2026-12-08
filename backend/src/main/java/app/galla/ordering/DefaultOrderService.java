package app.galla.ordering;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.common.BusinessDate;
import app.galla.common.Money;
import app.galla.ordering.OrderDtos.*;
import app.galla.ordering.OrderRepository.*;
import app.galla.override.OverrideService;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Order lifecycle (plan 5.1), KOT creation (5.2), table status (5.10) and transfer/merge (5.11). */
@Service
class DefaultOrderService implements OrderService {
  private final app.galla.menutimes.MenuTimeService menuTimes;
  private final OrderRepository repo; private final OverrideService override; private final AuditLog audit; private final Clock clock; private final app.galla.reporting.DayCloseGuard dayClose; private final org.springframework.context.ApplicationEventPublisher events; private final app.galla.pricing.PriceRuleService priceRules;
  DefaultOrderService(app.galla.menutimes.MenuTimeService menuTimes, app.galla.pricing.PriceRuleService priceRules, OrderRepository repo, OverrideService override, AuditLog audit, Clock clock, app.galla.reporting.DayCloseGuard dayClose, org.springframework.context.ApplicationEventPublisher events) { this.menuTimes = menuTimes; this.priceRules = priceRules; this.events = events; this.repo = repo; this.override = override; this.audit = audit; this.clock = clock; this.dayClose = dayClose; }

  private void log(UUID t, UUID u, String action, UUID id, Map<String, Object> data) { audit.record(AuditEvent.tenantUser(t, u, action, "order", id, data)); }
  private static ApiException unprocessable(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }

  private OrderRow lock(UUID t, UUID id) { return repo.lockOrder(t, id).orElseThrow(() -> ApiException.notFound("Order")); }
  private static void requireOpenForEdit(OrderRow o) {
    if (!"OPEN".equals(o.status()) && !"BILLED".equals(o.status())) throw ApiException.conflict("ORDER_CLOSED", "This order is " + o.status().toLowerCase() + " and can no longer be changed");
  }
  private OrderDetail detail(UUID t, UUID id) {
    var s = repo.summary(t, id).orElseThrow(() -> ApiException.notFound("Order"));
    var ver = repo.orderVersion(t, id);
    return new OrderDetail(s, repo.notes(t, id), ver, repo.items(t, id), repo.kots(t, id));
  }

  @Override @Transactional public OrderDetail create(UUID t, UUID user, OrderIn in) {
    var clk = repo.outletClock(t, in.outletId()).orElseThrow(() -> ApiException.notFound("Outlet"));
    UUID table = null;
    if ("DINE_IN".equals(in.orderType())) {
      if (in.tableId() == null) throw unprocessable("TABLE_REQUIRED", "Choose a table for a dine-in order");
      var tr = repo.table(t, in.tableId()).filter(x -> x.outletId().equals(in.outletId())).orElseThrow(() -> ApiException.notFound("Table"));
      if (!tr.active()) throw ApiException.conflict("TABLE_INACTIVE", "This table is disabled");
      if (repo.tableBusy(t, tr.id())) throw ApiException.conflict("TABLE_OCCUPIED", "This table already has a running order");
      table = tr.id();
    } else if (in.tableId() != null) throw unprocessable("TABLE_NOT_ALLOWED", "Only dine-in orders have a table");
    var date = BusinessDate.of(clock.instant(), clk.timezone(), clk.dayStartHour());
    dayClose.requireOpen(t, in.outletId(), date);
    var no = repo.nextOrderNo(in.outletId(), date);
    var id = repo.insertOrder(t, in.outletId(), no, date, in.orderType(), table, in.guestCount(), in.notes() == null || in.notes().isBlank() ? null : in.notes().trim(), user);
    log(t, user, "ORDER_CREATED", id, Map.of("orderNo", no, "type", in.orderType()));
    return detail(t, id);
  }
  @Override @Transactional public OrderDetail createPartner(UUID t, UUID user, PartnerOrderIn in) {
    if (in.items() == null || in.items().isEmpty()) throw unprocessable("NO_ITEMS", "An online order needs at least one item");
    var clk = repo.outletClock(t, in.outletId()).orElseThrow(() -> ApiException.notFound("Outlet"));
    var date = BusinessDate.of(clock.instant(), clk.timezone(), clk.dayStartHour());
    dayClose.requireOpen(t, in.outletId(), date);
    var notes = in.notes() == null || in.notes().isBlank() ? null : in.notes().trim();
    if (notes != null && notes.length() > 300) notes = notes.substring(0, 300);
    var no = repo.nextOrderNo(in.outletId(), date);
    var id = repo.insertPartnerOrder(t, in.outletId(), no, date, notes, user, in.partnerName(), in.externalRef());
    log(t, user, "ORDER_CREATED", id, Map.of("orderNo", no, "type", "DELIVERY", "source", "PARTNER", "partner", in.partnerName(), "externalRef", in.externalRef()));
    for (var item : in.items()) addItem(t, user, id, item);
    return sendToKitchen(t, user, id);
  }
  @Override public List<OrderSummary> list(UUID t, UUID outlet, String status) {
    if (repo.outletClock(t, outlet).isEmpty()) throw ApiException.notFound("Outlet");
    return repo.list(t, outlet, status);
  }
  @Override public OrderDetail get(UUID t, UUID order) { return detail(t, order); }

  private static BigDecimal quantity(String q) {
    var v = new BigDecimal(q);
    if (v.signum() <= 0) throw unprocessable("QUANTITY_INVALID", "Quantity must be greater than zero");
    return v.stripTrailingZeros().scale() < 0 ? v.setScale(0) : v.stripTrailingZeros();
  }

  @Override @Transactional public OrderDetail addItem(UUID t, UUID user, UUID order, ItemIn in) {
    var o = lock(t, order); requireOpenForEdit(o);
    var item = repo.menuItem(t, o.outletId(), in.menuItemId()).filter(MenuRow::active).orElseThrow(() -> ApiException.notFound("Menu item"));
    if (!item.available()) throw ApiException.conflict("ITEM_UNAVAILABLE", item.name() + " is not available right now");
    // Menu times (breakfast, lunch, dinner) apply to the restaurant's own orders; partner orders carry what the platform's customer already ordered.
    if (!"PARTNER".equals(o.orderSource())) { var why = menuTimes.refusal(t, o.outletId(), item.categoryId()); if (why.isPresent()) throw ApiException.conflict("ITEM_NOT_SERVED_NOW", why.get()); }
    var variants = repo.variants(t, item.id());
    VariantRow variant = null;
    if (in.variantId() != null) variant = variants.stream().filter(v -> v.id().equals(in.variantId())).findFirst().orElseThrow(() -> ApiException.notFound("Variant"));
    else if (!variants.isEmpty()) throw unprocessable("VARIANT_REQUIRED", "Choose a size/variant for " + item.name());
    var picks = in.modifierIds() == null ? List.<UUID>of() : in.modifierIds();
    if (new HashSet<>(picks).size() != picks.size()) throw unprocessable("MODIFIER_DUPLICATE", "A modifier was selected twice");
    var all = repo.modifiers(t, item.id());
    var chosen = new ArrayList<ModifierRow>();
    for (var id : picks) chosen.add(all.stream().filter(m -> m.id().equals(id)).findFirst().orElseThrow(() -> unprocessable("MODIFIER_INVALID", "A selected modifier does not belong to this item")));
    var groups = new LinkedHashMap<UUID, int[]>();
    for (var m : all) groups.putIfAbsent(m.groupId(), new int[] {m.minSelect(), m.maxSelect(), 0});
    for (var m : chosen) groups.get(m.groupId())[2]++;
    for (var g : groups.values()) {
      if (g[2] < g[0]) throw unprocessable("MODIFIER_MIN", "Select at least " + g[0] + " option(s) in each required group");
      if (g[2] > g[1]) throw unprocessable("MODIFIER_MAX", "Select at most " + g[1] + " option(s) in a group");
    }
    var list = variant != null ? variant.price() : item.basePrice();
    var unit = list; var source = "LIST"; UUID ruleId = null; String ruleName = null;
    // Partner orders keep the platform's own prices; everything else gets the rule that is running right now (plan 25.5).
    if (!"PARTNER".equals(o.orderSource())) {
      var clk = repo.outletClock(t, o.outletId()).orElseThrow(() -> ApiException.notFound("Outlet"));
      var hit = app.galla.pricing.PriceResolver.resolve(priceRules.activeRules(t, o.outletId()), java.time.ZoneId.of(clk.timezone()), clock.instant(), o.orderType(), o.tableId(), o.tableAreaId(), item.id(), variant == null ? null : variant.id(), item.categoryId(), list);
      if (hit.isPresent()) { unit = hit.get().price(); source = "PRICE_RULE"; ruleId = hit.get().rule().id(); ruleName = hit.get().rule().name(); }
    }
    var listUnit = list;
    for (var m : chosen) { unit = unit.add(m.price()); listUnit = listUnit.add(m.price()); }
    var name = variant != null ? item.name() + " (" + variant.name() + ")" : item.name();
    var qty = quantity(in.quantity());
    var id = repo.insertItem(t, order, new NewItem(item.id(), variant == null ? null : variant.id(), name, Money.round(unit), qty, item.taxProfileId(), item.stationId(),
        in.notes() == null || in.notes().isBlank() ? null : in.notes().trim(), source, Money.round(listUnit), ruleId, ruleName), chosen);
    if ("BILLED".equals(o.status())) repo.setStatus(t, order, "OPEN", null);   // new unbilled item: the order is running again (plan 5.1)
    log(t, user, "ORDER_ITEM_ADDED", order, ruleName == null ? Map.of("item", name, "quantity", qty.toPlainString(), "itemLineId", id.toString())
        : Map.of("item", name, "quantity", qty.toPlainString(), "itemLineId", id.toString(), "priceRule", ruleName));
    return detail(t, order);
  }

  @Override @Transactional public OrderDetail updateItem(UUID t, UUID user, UUID order, UUID item, ItemPatch p) {
    var o = lock(t, order); requireOpenForEdit(o);
    var row = repo.item(t, order, item).orElseThrow(() -> ApiException.notFound("Order item"));
    if (row.kotId() != null || !"ACTIVE".equals(row.status())) throw ApiException.conflict("ITEM_LOCKED", "This line was already sent to the kitchen. Add a new line or cancel it with approval.");
    if (repo.itemOnActiveBill(t, item)) throw ApiException.conflict("ITEM_BILLED", "This line is on a bill. Void the bill first.");
    repo.updateDraft(t, order, item, p.quantity() == null ? null : quantity(p.quantity()), p.notes());
    log(t, user, "ORDER_ITEM_CHANGED", order, Map.of("itemLineId", item.toString()));
    return detail(t, order);
  }
  @Override @Transactional public OrderDetail removeDraft(UUID t, UUID user, UUID order, UUID item) {
    var o = lock(t, order); requireOpenForEdit(o);
    var row = repo.item(t, order, item).orElseThrow(() -> ApiException.notFound("Order item"));
    if (row.kotId() != null) throw ApiException.conflict("ITEM_LOCKED", "This line was already sent to the kitchen. Cancel it with approval instead.");
    if (repo.itemOnActiveBill(t, item)) throw ApiException.conflict("ITEM_BILLED", "This line is on a bill. Void the bill first.");
    repo.deleteDraft(t, order, item);
    log(t, user, "ORDER_ITEM_REMOVED", order, Map.of("itemLineId", item.toString()));
    return detail(t, order);
  }

  /** One KOT per kitchen station, all or nothing: the whole method is one transaction. */
  @Override @Transactional public OrderDetail sendToKitchen(UUID t, UUID user, UUID order) {
    var o = lock(t, order);
    if (!"OPEN".equals(o.status())) throw ApiException.conflict("ORDER_NOT_OPEN", "Only a running order can be sent to the kitchen");
    var drafts = repo.drafts(t, order);
    if (drafts.isEmpty()) throw ApiException.conflict("NO_DRAFT_ITEMS", "There is nothing new to send to the kitchen");
    var byStation = new LinkedHashMap<UUID, List<UUID>>();
    for (var d : drafts) byStation.computeIfAbsent(d.stationId(), k -> new ArrayList<>()).add(d.id());
    var numbers = new ArrayList<Integer>(); var kotIds = new ArrayList<UUID>();
    for (var e : byStation.entrySet()) {
      int no = repo.nextKotNo(o.outletId(), o.businessDate());
      var kot = repo.insertKot(t, o.outletId(), order, no, o.businessDate(), e.getKey(), user);
      repo.assignKot(t, e.getValue(), kot);
      kotIds.add(kot); numbers.add(no);
    }
    events.publishEvent(new KotsSent(t, user, List.copyOf(kotIds)));
    log(t, user, "KOT_SENT", order, Map.of("kots", numbers.toString(), "lines", drafts.size()));
    return detail(t, order);
  }

  @Override @Transactional public OrderDetail cancelItem(UUID t, UUID user, String role, UUID order, UUID item, String reason, String token) {
    var o = lock(t, order); requireOpenForEdit(o);
    var row = repo.item(t, order, item).orElseThrow(() -> ApiException.notFound("Order item"));
    if (!"ACTIVE".equals(row.status())) throw ApiException.conflict("ITEM_ALREADY_CANCELLED", "This line is already cancelled");
    if (repo.itemOnActiveBill(t, item)) throw ApiException.conflict("ITEM_BILLED", "This line is on a bill. Void the bill first.");
    // a line already sent to the kitchen needs a manager's approval; a draft line is simply dropped
    UUID approver = row.kotId() == null ? null : override.approve(t, user, role, o.outletId(), token);
    repo.cancelItem(t, item, reason.trim());
    log(t, user, "ORDER_ITEM_CANCELLED", order, Map.of("itemLineId", item.toString(), "reason", reason.trim(), "approvedBy", Objects.toString(approver, "")));
    return detail(t, order);
  }

  @Override @Transactional public OrderDetail cancelOrder(UUID t, UUID user, String role, UUID order, String reason, String token) {
    var o = lock(t, order);
    if ("CANCELLED".equals(o.status())) throw ApiException.conflict("ORDER_CLOSED", "This order is already cancelled");
    if ("PAID".equals(o.status())) throw ApiException.conflict("ORDER_CLOSED", "A paid order cannot be cancelled");
    if (repo.hasActiveBill(t, order)) throw ApiException.conflict("ORDER_HAS_BILL", "Void the bill first, then cancel the order");
    UUID approver = null;
    if (repo.hasSentItems(t, order)) approver = override.approve(t, user, role, o.outletId(), token);
    repo.cancelAllLines(t, order, reason.trim());
    repo.setStatus(t, order, "CANCELLED", reason.trim());
    log(t, user, "ORDER_CANCELLED", order, Map.of("orderNo", o.orderNo(), "reason", reason.trim(), "approvedBy", Objects.toString(approver, "")));
    return detail(t, order);
  }

  @Override @Transactional public OrderDetail transfer(UUID t, UUID user, UUID order, UUID table) {
    var o = lock(t, order);
    if (!"OPEN".equals(o.status())) throw ApiException.conflict("ORDER_NOT_OPEN", "Only a running order can be moved to another table");
    if (!"DINE_IN".equals(o.orderType())) throw unprocessable("NOT_DINE_IN", "Only dine-in orders have a table");
    var tr = repo.table(t, table).filter(x -> x.outletId().equals(o.outletId())).orElseThrow(() -> ApiException.notFound("Table"));
    if (!tr.active()) throw ApiException.conflict("TABLE_INACTIVE", "This table is disabled");
    if (tr.id().equals(o.tableId())) throw unprocessable("SAME_TABLE", "The order is already on this table");
    if (repo.tableBusy(t, tr.id())) throw ApiException.conflict("TABLE_OCCUPIED", "This table already has a running order");
    repo.moveToTable(t, order, tr.id());
    log(t, user, "ORDER_TRANSFERRED", order, Map.of("from", Objects.toString(o.tableId(), ""), "to", tr.id().toString()));
    return detail(t, order);
  }

  @Override @Transactional public OrderDetail merge(UUID t, UUID user, UUID targetId, UUID sourceId) {
    if (targetId.equals(sourceId)) throw unprocessable("SAME_ORDER", "Choose a different order to merge");
    // lock in a fixed order so two concurrent merges cannot deadlock
    var first = targetId.compareTo(sourceId) < 0 ? targetId : sourceId;
    var a = lock(t, first); var b = lock(t, first.equals(targetId) ? sourceId : targetId);
    var target = first.equals(targetId) ? a : b; var source = first.equals(targetId) ? b : a;
    if (!"OPEN".equals(target.status()) || !"OPEN".equals(source.status())) throw ApiException.conflict("ORDER_NOT_OPEN", "Both orders must be running to merge");
    if (!target.outletId().equals(source.outletId())) throw ApiException.conflict("OUTLET_MISMATCH", "Orders from different outlets cannot be merged");
    if (repo.hasActiveBill(t, targetId) || repo.hasActiveBill(t, sourceId)) throw ApiException.conflict("ORDER_HAS_BILL", "An order with a bill cannot be merged. Void the bill first.");
    repo.moveActiveItems(t, sourceId, targetId);
    var reason = "MERGED_INTO:" + target.orderNo();
    repo.setStatus(t, sourceId, "CANCELLED", reason);   // its KOTs stay as history; its active lines now belong to the target
    log(t, user, "ORDER_MERGED", targetId, Map.of("source", sourceId.toString(), "sourceOrderNo", source.orderNo(), "targetOrderNo", target.orderNo()));
    return detail(t, targetId);
  }
}
