package app.galla.integration;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.integration.InboxDtos.*;
import app.galla.integration.OrderInboxRepository.OrderRow;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultOrderInboxService implements OrderInboxService {
  private static final int LIST_LIMIT = 200;
  private final OrderInboxRepository repo; private final AuditLog audit; private final ObjectMapper om; private final Clock clock;
  DefaultOrderInboxService(OrderInboxRepository repo, AuditLog audit, ObjectMapper om, Clock clock) { this.repo = repo; this.audit = audit; this.om = om; this.clock = clock; }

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
    // Accepting by itself (creating the internal order) arrives with the next slice, so an auto-accept order waits as MAPPED for now.
    var to = decision == IntakeRules.Decision.NEEDS_MAPPING ? ExternalStatus.NEEDS_MAPPING : decision == IntakeRules.Decision.EXPIRED ? ExternalStatus.EXPIRED : ExternalStatus.MAPPED;
    if (repo.move(id.get(), "RECEIVED", to.name(), null, null)) repo.addEvent(a.tenantId(), id.get(), "INTERNAL", to.name(), null, null, null);
    return new Received(id.get(), true, to.name());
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
    // An order a person has not accepted yet is no longer wanted; an accepted one is cancelled by rule once the next slice links the internal order.
    if (!repo.move(cur.id(), from.name(), to.name(), null, to == ExternalStatus.CANCELLED ? (reason == null ? "Cancelled by the platform" : reason) : null)) return EventResult.ILLEGAL_TRANSITION;
    return EventResult.APPLIED;
  }

  @Override @Transactional public int reevaluate(UUID accountId) {
    int changed = 0;
    for (var o : repo.waiting(accountId)) {
      InboundOrder in;
      try { in = om.readValue(o.payload(), InboundOrder.class); } catch (JsonProcessingException e) { continue; }
      var want = IntakeRules.decide(lineStates(accountId, in.lines()), false, false, false) == IntakeRules.Decision.NEEDS_MAPPING ? ExternalStatus.NEEDS_MAPPING : ExternalStatus.MAPPED;
      if (want.name().equals(o.status())) continue;
      if (repo.move(o.id(), o.status(), want.name(), null, null)) { repo.addEvent(o.tenantId(), o.id(), "INTERNAL", want.name(), null, null, null); changed++; }
    }
    return changed;
  }

  private OrderView view(OrderRow r) {
    InboundOrder in;
    try { in = om.readValue(r.payload(), InboundOrder.class); } catch (JsonProcessingException e) { throw new IllegalStateException("Stored order payload cannot be read", e); }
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
  @Override @Transactional public OrderView reject(UUID t, UUID user, UUID id, String reason) {
    sweep(t);
    var cur = repo.order(t, id).orElseThrow(() -> ApiException.notFound("Online order"));
    var from = ExternalStatus.valueOf(cur.status());
    if (from == ExternalStatus.REJECTED) return view(cur);
    if (!from.canMoveTo(ExternalStatus.REJECTED)) throw illegal(from.name(), "REJECTED");
    if (!repo.move(id, from.name(), "REJECTED", reason.trim(), null)) throw ApiException.conflict("ORDER_CHANGED", "The order changed while you were rejecting it. Open it again.");
    repo.addEvent(t, id, "INTERNAL", "REJECTED", null, json(Map.of("reason", reason.trim())), user);
    audit.record(AuditEvent.tenantUser(t, user, "ONLINE_ORDER_REJECTED", "external_order", id, Map.of("externalOrderId", cur.externalOrderId(), "provider", cur.provider(), "reason", reason.trim())));
    return view(repo.order(t, id).orElseThrow());
  }
}
