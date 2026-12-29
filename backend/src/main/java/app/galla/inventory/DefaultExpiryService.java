package app.galla.inventory;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.inventory.ExpiryDtos.*;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultExpiryService implements ExpiryService {
  private final ExpiryRepository repo; private final AuditLog audit;
  DefaultExpiryService(ExpiryRepository repo, AuditLog audit) { this.repo = repo; this.audit = audit; }

  @Override public ExpiryView list(UUID t, UUID o) {
    if (!repo.outletExists(t, o)) throw ApiException.notFound("Outlet");
    var lots = repo.open(t, o);
    int expired = (int) lots.stream().filter(l -> l.daysLeft() < 0).count();
    int soon = (int) lots.stream().filter(l -> l.daysLeft() >= 0 && l.daysLeft() <= 3).count();
    return new ExpiryView(lots, expired, soon);
  }
  @Override @Transactional public Lot add(UUID t, UUID user, LotIn in) {
    if (!repo.outletExists(t, in.outletId())) throw ApiException.notFound("Outlet");
    var note = in.note() == null || in.note().isBlank() ? null : in.note().trim();
    var id = repo.add(t, in.outletId(), in.stockItemId(), in.quantity(), in.expiresOn(), note, user);
    if (id == null) throw ApiException.notFound("Stock item");
    audit.record(AuditEvent.tenantUser(t, user, "STOCK_EXPIRY_ADDED", "stock_item", in.stockItemId(), Map.of("expiresOn", in.expiresOn().toString())));
    return repo.open(t, in.outletId()).stream().filter(l -> l.id().equals(id)).findFirst().orElseThrow();
  }
  @Override @Transactional public void close(UUID t, UUID user, UUID id, String outcome) {
    if (!"USED".equals(outcome) && !"THROWN".equals(outcome)) throw new ApiException(HttpStatus.BAD_REQUEST, "BAD_OUTCOME", "Outcome must be USED or THROWN");
    if (!repo.close(t, id, outcome)) throw ApiException.notFound("Open batch");
    audit.record(AuditEvent.tenantUser(t, user, "STOCK_EXPIRY_" + outcome, "stock_expiry_lot", id, Map.of()));
  }
}
