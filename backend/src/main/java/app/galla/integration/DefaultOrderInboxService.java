package app.galla.integration;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.integration.InboxDtos.*;
import app.galla.integration.OrderInboxRepository.OrderRow;
import app.galla.ordering.OrderDtos.ItemIn;
import app.galla.ordering.OrderDtos.PartnerOrderIn;
import app.galla.ordering.OrderService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultOrderInboxService implements OrderInboxService {
  private static final int LIST_LIMIT = 200;
  private static final Logger LOG = LoggerFactory.getLogger(DefaultOrderInboxService.class);
  private static final java.util.regex.Pattern QTY = java.util.regex.Pattern.compile("^\\d{1,4}(\\.\\d{1,3})?$");
  private final OrderInboxRepository repo; private final AuditLog audit; private final ObjectMapper om; private final Clock clock; private final OrderService kitchen; private final OutboundQueue outbound; private final TransactionTemplate nested;
  DefaultOrderInboxService(OrderInboxRepository repo, AuditLog audit, ObjectMapper om, Clock clock, OrderService kitchen, OutboundQueue outbound, PlatformTransactionManager tm) {
    this.repo = repo; this.audit = audit; this.om = om; this.clock = clock; this.kitchen = kitchen; this.outbound = outbound;
    // A savepoint: when an automatic step fails, only that step is undone and the order stays in the inbox for a person.
    this.nested = new TransactionTemplate(tm); this.nested.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
  }
  private InboundOrder parse(OrderRow r) {
    try { return om.readValue(r.payload(), InboundOrder.class); } catch (JsonProcessingException e) { throw new IllegalStateException("Stored order payload cannot be read", e); }
  }

  private String json(Object o) { try { return om.writeValueAsString(o); } catch (JsonProcessingException e) { throw new IllegalStateException(e); } }
  private static String key(String itemId, String variantKey) { return itemId + "\u0000" + variantKey; }
  private static ApiException illegal(String from, String to) { return ApiException.conflict("ILLEGAL_TRANSITION", "An order that is " + from + " cannot become " + to); }

  /** Mapping state of each line right now: MAPPED, IGNORED or UNMAPPED. */
  private List<String> lineStates(UUID accountId, List<InboundOrder.Line> lines) {
    var found = repo.mappingStates(accountId, lines.stream().map(InboundOrder.Line::externalItemId).distinct().toList());
    var out = new ArrayList<String>();
    for (var l : lines) out.add(found.getOrDefault(key(l.externalItemId(), l.variantKey()), IntakeRules.UNMAPPED));
    return out;
  }

  @Override @Transactional public Received receive(UUID accountId, InboundOrder in) {
    var problem = in.problem();
    if (problem != null) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", problem);
    var a = repo.account(accountId).orElseThrow(() -> ApiException.notFound("Integration account"));
    if ("DISABLED".equals(a.status())) throw ApiException.conflict("INTEGRATION_DISABLED", "This integration account is disabled");
    var now = clock.instant(); var acceptBy = now.plusSeconds(a.acceptSlaSeconds());
    var id = repo.insertOrder(a, in.externalOrderId(), json(in), now, acceptBy, in.paymentMode() == null ? "UNKNOWN" : in.paymentMode(), in.providerTotal());
    if (id.isEmpty()) { var existing = repo.byExternal(accountId, in.externalOrderId()).orElseThrow(); return new Received(existing.id(), false, existing.status()); }
    repo.addEvent(a.tenantId(), id.get(), "INBOUND", "RECEIVED", null, null, null);
    var decision = IntakeRules.decide(lineStates(accountId, in.lines()), false, a.autoAccept(), a.storeOpen());
    var to = decision == IntakeRules.Decision.NEEDS_MAPPING ? ExternalStatus.NEEDS_MAPPING : decision == IntakeRules.Decision.EXPIRED ? ExternalStatus.EXPIRED : ExternalStatus.MAPPED;
    var finalStatus = to.name();
    if (repo.move(id.get(), "RECEIVED", to.name(), null, null)) repo.addEvent(a.tenantId(), id.get(), "INTERNAL", to.name(), null, null, null);
    if (decision == IntakeRules.Decision.AUTO_ACCEPT && tryAutoAccept(repo.order(a.tenantId(), id.get()).orElseThrow())) finalStatus = ExternalStatus.ACCEPTED.name();
    return new Received(id.get(), true, finalStatus);
  }

  @Override @Transactional public EventResult applyProviderStatus(UUID accountId, String externalOrderId, ExternalStatus to, String providerEventId, String reason) {
    var o = repo.byExternal(accountId, externalOrderId);
    if (o.isEmpty()) return EventResult.UNKNOWN_ORDER;
    var cur = o.get();
    var detail = reason == null ? null : json(Map.of("reason", reason));
    if (!repo.addEvent(cur.tenantId(), cur.id(), "INBOUND", to.name(), providerEventId, detail, null)) return EventResult.DUPLICATE_EVENT;
    var from = ExternalStatus.valueOf(cur.status());
    if (from == to) return EventResult.NO_CHANGE;
    if (!from.canMoveTo(to)) return EventResult.ILLEGAL_TRANSITION;
    var why = reason == null || reason.isBlank() ? "Cancelled by the platform" : reason.trim();
    if (!repo.move(cur.id(), from.name(), to.name(), null, to == ExternalStatus.CANCELLED ? why : null)) return EventResult.ILLEGAL_TRANSITION;
    // An order nobody accepted is simply no longer wanted. One already in the kitchen is cancelled by the normal order rules (a billed or paid one is not: a person is told).
    if (to == ExternalStatus.CANCELLED) outbound.enqueue(cur.tenantId(), cur.accountId(), "ACK_CANCEL", cur.id(), json(Map.of("reason", why)), "ext:" + cur.id() + ":ACK_CANCEL");
    if (to == ExternalStatus.CANCELLED && cur.orderId() != null) cancelInternal(cur, why);
    return EventResult.APPLIED;
  }

  @Override @Transactional public int reevaluate(UUID accountId) {
    var account = repo.account(accountId); int changed = 0;
    for (var o : repo.waiting(accountId)) {
      var now = clock.instant();
      if (!o.acceptBy().isAfter(now)) continue;   // past its deadline: it expires the next time anyone looks, it is not revived
      var in = parse(o);
      var decision = IntakeRules.decide(lineStates(accountId, in.lines()), false, account.map(OrderInboxRepository.AccountRef::autoAccept).orElse(false), account.map(OrderInboxRepository.AccountRef::storeOpen).orElse(false));
      var want = decision == IntakeRules.Decision.NEEDS_MAPPING ? ExternalStatus.NEEDS_MAPPING : ExternalStatus.MAPPED;
      if (want.name().equals(o.status())) continue;
      if (!repo.move(o.id(), o.status(), want.name(), null, null)) continue;
      repo.addEvent(o.tenantId(), o.id(), "INTERNAL", want.name(), null, null, null); changed++;
      if (decision == IntakeRules.Decision.AUTO_ACCEPT) tryAutoAccept(repo.order(o.tenantId(), o.id()).orElseThrow());
    }
    return changed;
  }

  private static String quantity(InboundOrder.Line l) {
    var q = l.quantity().stripTrailingZeros().toPlainString();
    if (!QTY.matcher(q).matches()) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "QUANTITY_UNSUPPORTED", "The quantity " + q + " of " + l.name() + " cannot be put on a Galla order");
    return q;
  }
  /** Creates the delivery order in the kitchen and links it. Throws when the order cannot be placed; the caller decides whether that stops a person or only the automatic path. */
  private void place(OrderRow cur, UUID actor, boolean auto) {
    var in = parse(cur);
    var found = repo.targets(cur.accountId(), in.lines().stream().map(InboundOrder.Line::externalItemId).distinct().toList());
    var items = new ArrayList<ItemIn>();
    for (var l : in.lines()) {
      var m = found.get(key(l.externalItemId(), l.variantKey()));
      if (m == null) throw ApiException.conflict("NEEDS_MAPPING", "Map " + l.name() + " to a Galla item first");
      if (!IntakeRules.MAPPED.equals(m.status())) continue;
      items.add(new ItemIn(m.menuItemId(), m.variantId(), quantity(l), null, null));
    }
    if (items.isEmpty()) throw ApiException.conflict("NEEDS_MAPPING", "This order has no item that can be cooked");
    var note = "Online " + cur.accountName() + " #" + cur.externalOrderId() + (in.note() == null || in.note().isBlank() ? "" : " - " + in.note().trim());
    var placed = kitchen.createPartner(cur.tenantId(), actor, new PartnerOrderIn(cur.outletId(), cur.accountName(), cur.externalOrderId(), note, items));
    var orderId = placed.order().id();
    if (!repo.markAccepted(cur.id(), orderId, actor, auto, clock.instant())) throw ApiException.conflict("ORDER_CHANGED", "The order changed while you were accepting it. Open it again.");
    repo.addEvent(cur.tenantId(), cur.id(), "INTERNAL", "ACCEPTED", null, json(Map.of("orderId", orderId.toString(), "orderNo", placed.order().orderNo(), "auto", auto)), auto ? null : actor);
    outbound.enqueue(cur.tenantId(), cur.accountId(), "ACCEPT", cur.id(), json(Map.of("orderId", orderId.toString())), "ext:" + cur.id() + ":ACCEPT");
    var data = new java.util.LinkedHashMap<String, Object>(); data.put("externalOrderId", cur.externalOrderId()); data.put("provider", cur.provider()); data.put("orderId", orderId.toString()); data.put("auto", auto);
    audit.record(auto ? AuditEvent.system(cur.tenantId(), "ONLINE_ORDER_ACCEPTED", "external_order", cur.id(), data) : AuditEvent.tenantUser(cur.tenantId(), actor, "ONLINE_ORDER_ACCEPTED", "external_order", cur.id(), data));
  }
  /** Auto-accept never blocks intake: any failure leaves the order MAPPED with a note, for a person to accept or reject. */
  private boolean tryAutoAccept(OrderRow cur) {
    var owner = repo.tenantOwner(cur.tenantId());
    try {
      if (owner.isEmpty()) throw ApiException.conflict("NO_OWNER", "The restaurant has no active owner to record the order against");
      nested.executeWithoutResult(s -> place(cur, owner.get(), true));
      return true;
    } catch (RuntimeException e) {
      var code = e instanceof ApiException ae ? ae.code() : "INTERNAL_ERROR";
      if (!(e instanceof ApiException)) LOG.warn("Auto-accept of online order {} failed: {}", cur.id(), e.toString());
      repo.addEvent(cur.tenantId(), cur.id(), "INTERNAL", "AUTO_ACCEPT_FAILED", null, json(Map.of("code", code, "message", e instanceof ApiException ? String.valueOf(e.getMessage()) : "Unexpected error")), null);
      return false;
    }
  }
  /** The platform cancelled an order that is already in the kitchen. Uses the normal cancel rules as the owner; if they refuse, a person is told through a history entry and an audit record. */
  private void cancelInternal(OrderRow cur, String why) {
    var owner = repo.tenantOwner(cur.tenantId());
    var text = why.length() > 200 ? why.substring(0, 200) : why;
    try {
      if (owner.isEmpty()) throw ApiException.conflict("NO_OWNER", "The restaurant has no active owner to cancel the order");
      nested.executeWithoutResult(s -> kitchen.cancelOrder(cur.tenantId(), owner.get(), "OWNER", cur.orderId(), "Online: " + text, null));
      repo.addEvent(cur.tenantId(), cur.id(), "INTERNAL", "KITCHEN_ORDER_CANCELLED", null, null, null);
    } catch (RuntimeException e) {
      var code = e instanceof ApiException ae ? ae.code() : "INTERNAL_ERROR";
      if (!(e instanceof ApiException)) LOG.warn("Cancelling the kitchen order of online order {} failed: {}", cur.id(), e.toString());
      repo.addEvent(cur.tenantId(), cur.id(), "INTERNAL", "KITCHEN_CANCEL_NEEDS_ATTENTION", null, json(Map.of("code", code)), null);
      audit.record(AuditEvent.system(cur.tenantId(), "ONLINE_ORDER_KITCHEN_CANCEL_FAILED", "external_order", cur.id(), Map.of("externalOrderId", cur.externalOrderId(), "orderId", String.valueOf(cur.orderId()), "code", code)));
    }
  }

  @Override @Transactional public OrderView accept(UUID t, UUID user, UUID id) {
    sweep(t);
    var cur = repo.order(t, id).orElseThrow(() -> ApiException.notFound("Online order"));
    var from = ExternalStatus.valueOf(cur.status());
    if (from == ExternalStatus.ACCEPTED) return view(cur);
    if (from == ExternalStatus.NEEDS_MAPPING) throw ApiException.conflict("NEEDS_MAPPING", "Map every item of this order first");
    if (from == ExternalStatus.EXPIRED) throw ApiException.conflict("ORDER_EXPIRED", "The accept-by time has passed");
    if (from != ExternalStatus.MAPPED) throw illegal(from.name(), "ACCEPTED");
    place(cur, user, false);
    return view(repo.order(t, id).orElseThrow());
  }

  private OrderView view(OrderRow r) {
    var in = parse(r);
    var states = lineStates(r.accountId(), in.lines()); var lines = new ArrayList<LineView>();
    for (int i = 0; i < in.lines().size(); i++) {
      var l = in.lines().get(i);
      lines.add(new LineView(l.externalItemId(), l.variantKey(), l.name(), l.quantity().stripTrailingZeros().toPlainString(), l.unitPrice().setScale(2, java.math.RoundingMode.HALF_UP).toPlainString(), states.get(i)));
    }
    return new OrderView(r.id(), r.accountId(), r.accountName(), r.provider(), r.externalOrderId(), r.status(), r.receivedAt(), r.acceptBy(), r.acceptedAt(), r.autoAccepted(), r.paymentMode(),
        r.providerTotal() == null ? null : r.providerTotal().setScale(2, java.math.RoundingMode.HALF_UP).toPlainString(), in.note(), r.rejectReason(), r.cancelReason(), r.orderId(), lines, r.version());
  }
  /** Orders past their deadline become EXPIRED the next time anyone looks (a background sweep can be added later without changing this). */
  private void sweep(UUID t) {
    for (var id : repo.expireOverdue(t, clock.instant())) repo.addEvent(t, id, "INTERNAL", "EXPIRED", null, null, null);
  }

  @Override @Transactional public List<OrderView> orders(UUID t, UUID outletId, String status) {
    if (outletId != null && !repo.outletBelongsToTenant(t, outletId)) throw ApiException.notFound("Outlet");
    if (status != null) { try { ExternalStatus.valueOf(status); } catch (IllegalArgumentException e) { throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "Unknown status"); } }
    sweep(t);
    return repo.orders(t, outletId, status, LIST_LIMIT).stream().map(this::view).toList();
  }
  @Override @Transactional public InboxDetail detail(UUID t, UUID id) {
    sweep(t);
    var r = repo.order(t, id).orElseThrow(() -> ApiException.notFound("Online order"));
    return new InboxDetail(view(r), repo.events(t, id));
  }
  private static final Map<ExternalStatus, String> PUSH = Map.of(ExternalStatus.PREPARING, "MARK_PREPARING", ExternalStatus.READY, "MARK_READY", ExternalStatus.HANDED_OVER, "HANDOVER");
  @Override @Transactional public OrderView progress(UUID t, UUID user, UUID id, ExternalStatus to) {
    var job = PUSH.get(to);
    if (job == null) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "Only PREPARING, READY or HANDED_OVER can be set here");
    var cur = repo.order(t, id).orElseThrow(() -> ApiException.notFound("Online order"));
    var from = ExternalStatus.valueOf(cur.status());
    if (from == to) return view(cur);
    if (!from.canMoveTo(to)) throw illegal(from.name(), to.name());
    if (!repo.move(id, from.name(), to.name(), null, null)) throw ApiException.conflict("ORDER_CHANGED", "The order changed. Open it again.");
    repo.addEvent(t, id, "INTERNAL", to.name(), null, null, user);
    outbound.enqueue(t, cur.accountId(), job, id, json(Map.of("status", to.name())), "ext:" + id + ":" + job);
    audit.record(AuditEvent.tenantUser(t, user, "ONLINE_ORDER_" + to.name(), "external_order", id, Map.of("externalOrderId", cur.externalOrderId(), "provider", cur.provider())));
    return view(repo.order(t, id).orElseThrow());
  }
  @Override @Transactional public OrderView reject(UUID t, UUID user, UUID id, String reason) {
    sweep(t);
    var cur = repo.order(t, id).orElseThrow(() -> ApiException.notFound("Online order"));
    var from = ExternalStatus.valueOf(cur.status());
    if (from == ExternalStatus.REJECTED) return view(cur);
    if (!from.canMoveTo(ExternalStatus.REJECTED)) throw illegal(from.name(), "REJECTED");
    if (!repo.move(id, from.name(), "REJECTED", reason.trim(), null)) throw ApiException.conflict("ORDER_CHANGED", "The order changed while you were rejecting it. Open it again.");
    repo.addEvent(t, id, "INTERNAL", "REJECTED", null, json(Map.of("reason", reason.trim())), user);
    outbound.enqueue(t, cur.accountId(), "REJECT", id, json(Map.of("reason", reason.trim())), "ext:" + id + ":REJECT");
    audit.record(AuditEvent.tenantUser(t, user, "ONLINE_ORDER_REJECTED", "external_order", id, Map.of("externalOrderId", cur.externalOrderId(), "provider", cur.provider(), "reason", reason.trim())));
    return view(repo.order(t, id).orElseThrow());
  }
}
