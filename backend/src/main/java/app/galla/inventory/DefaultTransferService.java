package app.galla.inventory;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.inventory.StockOpsDtos.*;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultTransferService implements TransferService {
  private final TransferRepository repo; private final InventoryRepository inv; private final AuditLog audit; private final Clock clock;
  DefaultTransferService(TransferRepository repo, InventoryRepository inv, AuditLog audit, Clock clock) { this.repo = repo; this.inv = inv; this.audit = audit; this.clock = clock; }

  private TransferRepository.Head head(UUID t, UUID id, boolean lock) { return repo.head(t, id, lock).orElseThrow(() -> ApiException.notFound("Transfer")); }

  @Override public List<XferRow> list(UUID t, UUID outlet) {
    if (!inv.outletExists(t, outlet)) throw ApiException.notFound("Outlet");
    return repo.list(t, outlet, 100);
  }
  @Override public XferView get(UUID t, UUID id) { head(t, id, false); return repo.view(t, id); }

  @Override @Transactional public XferView create(UUID t, UUID user, XferIn in) {
    if (in.fromOutletId().equals(in.toOutletId())) throw StockLedger.bad("SAME_OUTLET", "Pick two different outlets.");
    if (!inv.outletExists(t, in.fromOutletId()) || !inv.outletExists(t, in.toOutletId())) throw ApiException.notFound("Outlet");
    var seen = new HashSet<UUID>(); var prepared = new java.util.ArrayList<Object[]>();
    for (var l : in.lines()) {
      if (!seen.add(l.stockItemId())) throw StockLedger.bad("DUPLICATE_ITEM", "Each item can appear once in a transfer. Add the quantities together.");
      var it = StockLedger.trackedItem(inv, t, l.stockItemId());
      prepared.add(new Object[] {it.id(), StockLedger.toBase(inv, it, l.quantity(), l.unit())});
    }
    var id = UUID.randomUUID();
    repo.insert(id, t, in.fromOutletId(), in.toOutletId(), inv.nextNumber(in.fromOutletId(), "TRF"), in.note() == null || in.note().isBlank() ? null : in.note().trim(), user);
    for (var p : prepared) repo.insertLine(id, (UUID) p[0], (BigDecimal) p[1]);
    audit.record(AuditEvent.tenantUser(t, user, "STOCK_TRANSFER_CREATED", "stock_transfer", id, Map.of("lines", prepared.size())));
    return repo.view(t, id);
  }

  @Override @Transactional public XferView send(UUID t, UUID user, UUID id) {
    var h = head(t, id, true);
    if (!"DRAFT".equals(h.status())) throw ApiException.conflict("NOT_DRAFT", "This transfer was already sent or cancelled.");
    for (var l : repo.lines(id)) {
      var it = StockLedger.trackedItem(inv, t, l.stockItemId());
      var lv = inv.lockLevel(t, h.fromOutlet(), it.id());
      var cost = Costing.outflow(lv);
      if ("UNKNOWN".equals(cost.basis())) throw ApiException.conflict("COST_UNKNOWN", it.name() + " has no known price yet, so it cannot be moved. Record a purchase or opening stock for it first.");
      StockLedger.append(inv, clock, t, user, h.fromOutlet(), it.id(), "TRANSFER_OUT", l.qtySent().negate(), cost.basis(), cost.unit(), h.number(), "TRANSFER", id, "TRF:" + id + ":" + it.id() + ":OUT");
      repo.setSentCost(id, it.id(), cost.unit());
    }
    repo.markSent(id, user, clock.instant());
    audit.record(AuditEvent.tenantUser(t, user, "STOCK_TRANSFER_SENT", "stock_transfer", id, Map.of("number", h.number())));
    return repo.view(t, id);
  }

  @Override @Transactional public XferView receive(UUID t, UUID user, UUID id, XferReceiveIn in) {
    var h = head(t, id, true);
    if (!"IN_TRANSIT".equals(h.status())) throw ApiException.conflict("NOT_IN_TRANSIT", "Only a transfer that has been sent can be received.");
    var lines = repo.lines(id);
    var arrived = new HashMap<UUID, BigDecimal>();
    if (in != null && in.arrived() != null) {
      var byItem = new HashMap<UUID, XferLineView>(); for (var l : lines) byItem.put(l.stockItemId(), l);
      for (var a : in.arrived()) {
        var line = byItem.get(a.stockItemId());
        if (line == null) throw StockLedger.bad("NOT_IN_TRANSFER", "That item is not part of this transfer.");
        if (arrived.containsKey(a.stockItemId())) throw StockLedger.bad("DUPLICATE_ITEM", "Each item can appear once.");
        var it = inv.item(t, a.stockItemId()).orElseThrow(() -> ApiException.notFound("Stock item"));
        var q = a.quantity().signum() == 0 ? BigDecimal.ZERO : StockLedger.toBase(inv, it, a.quantity(), a.unit());
        if (q.compareTo(line.qtySent()) > 0) throw StockLedger.bad("MORE_THAN_SENT", "More " + it.name() + " arrived than was sent. Fix the quantity, or ask the sending outlet to correct the transfer.");
        arrived.put(a.stockItemId(), q);
      }
    }
    for (var l : lines) {
      var q = arrived.getOrDefault(l.stockItemId(), l.qtySent());
      if (q.signum() > 0) {
        inv.lockLevel(t, h.toOutlet(), l.stockItemId());
        StockLedger.append(inv, clock, t, user, h.toOutlet(), l.stockItemId(), "TRANSFER_IN", q, "ACTUAL", l.unitCost(), h.number(), "TRANSFER", id, "TRF:" + id + ":" + l.stockItemId() + ":IN");
      }
      String why = q.compareTo(l.qtySent()) < 0 && in != null && in.reasons() != null ? in.reasons().get(l.stockItemId()) : null;
      if (why != null && !java.util.Set.of("DAMAGED", "MISSING", "OTHER").contains(why)) throw StockLedger.bad("BAD_REASON", "The reason must be DAMAGED, MISSING or OTHER.");
      repo.setReceived(id, l.stockItemId(), q, why);
    }
    repo.markReceived(id, user, clock.instant());
    audit.record(AuditEvent.tenantUser(t, user, "STOCK_TRANSFER_RECEIVED", "stock_transfer", id, Map.of("number", h.number())));
    return repo.view(t, id);
  }

  @Override @Transactional public XferView cancel(UUID t, UUID user, UUID id) {
    var h = head(t, id, true);
    if ("DRAFT".equals(h.status())) { repo.markCancelled(id); }
    else if ("IN_TRANSIT".equals(h.status())) {
      for (var l : repo.lines(id)) {     // the stock goes back to the sender at the price it left at
        inv.lockLevel(t, h.fromOutlet(), l.stockItemId());
        StockLedger.append(inv, clock, t, user, h.fromOutlet(), l.stockItemId(), "TRANSFER_IN", l.qtySent(), "ACTUAL", l.unitCost(), "Cancelled " + h.number(), "TRANSFER", id, "TRF:" + id + ":" + l.stockItemId() + ":BACK");
      }
      repo.markCancelled(id);
    } else throw ApiException.conflict("CANNOT_CANCEL", "A transfer that was already received or cancelled cannot be cancelled.");
    audit.record(AuditEvent.tenantUser(t, user, "STOCK_TRANSFER_CANCELLED", "stock_transfer", id, Map.of("number", h.number())));
    return repo.view(t, id);
  }
}
