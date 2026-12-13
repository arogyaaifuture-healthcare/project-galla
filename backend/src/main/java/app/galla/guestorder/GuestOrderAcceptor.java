package app.galla.guestorder;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.ordering.OrderDtos.ItemIn;
import app.galla.ordering.OrderDtos.OrderIn;
import app.galla.ordering.OrderService;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Turns a guest order into real order lines and sends them to the kitchen, all or nothing. */
@Component
class GuestOrderAcceptor {
  private final GuestOrderRepository repo; private final OrderService orders; private final AuditLog audit;
  GuestOrderAcceptor(GuestOrderRepository repo, OrderService orders, AuditLog audit) { this.repo = repo; this.orders = orders; this.audit = audit; }

  @Transactional
  UUID accept(UUID tenant, UUID id, UUID actor, boolean auto) {
    var g = repo.lock(tenant, id).orElseThrow(() -> ApiException.notFound("Guest order"));
    if (!"PENDING".equals(g.status())) throw ApiException.conflict("ALREADY_DECIDED", "This order was already " + ("REJECTED".equals(g.status()) ? "turned down" : "accepted"));
    var table = repo.byTable(tenant, g.tableId()).orElseThrow(() -> ApiException.notFound("Table"));
    if (!table.tableActive()) throw ApiException.conflict("TABLE_INACTIVE", "This table is disabled");
    var open = repo.openOrder(tenant, g.tableId());
    UUID order;
    if (open.isPresent()) {
      if ("BILLED".equals(open.get().status())) throw ApiException.conflict("TABLE_BILLED", "The bill for this table is already made. Add these items from the order screen instead.");
      order = open.get().id();
      if (auto && repo.draftCount(tenant, order) > 0) throw ApiException.conflict("TABLE_BUSY", "Staff are in the middle of an order for this table");   // sending would also send their unsent items
    } else order = orders.create(tenant, actor, new OrderIn(g.outletId(), "DINE_IN", g.tableId(), null, null)).order().id();
    boolean first = true;
    for (var l : g.lines()) {
      var notes = l.notes() == null || l.notes().isBlank() ? null : l.notes().trim();
      if (first) {      // the guest's own words ride on the first line so the kitchen reads them
        var extra = ((g.guestName() == null ? "" : g.guestName().trim() + ": ") + (g.note() == null ? "" : g.note().trim())).trim();
        if (!extra.isEmpty()) notes = notes == null ? extra : notes + " | " + extra;
        if (notes != null && notes.length() > 200) notes = notes.substring(0, 200);
        first = false;
      }
      orders.addItem(tenant, actor, order, new ItemIn(l.menuItemId(), l.variantId(), l.quantity(), notes, l.modifierIds() == null || l.modifierIds().isEmpty() ? null : l.modifierIds()));
    }
    orders.sendToKitchen(tenant, actor, order);
    if (!repo.decide(id, auto ? "AUTO_ACCEPTED" : "ACCEPTED", order, actor, null)) throw ApiException.conflict("ALREADY_DECIDED", "This order was just decided by someone else");
    var data = Map.<String, Object>of("table", table.tableName(), "orderId", order.toString(), "lines", g.lines().size());
    audit.record(auto ? AuditEvent.system(tenant, "GUEST_ORDER_AUTO_ACCEPTED", "guest_order", id, data) : AuditEvent.tenantUser(tenant, actor, "GUEST_ORDER_ACCEPTED", "guest_order", id, data));
    return order;
  }
}
