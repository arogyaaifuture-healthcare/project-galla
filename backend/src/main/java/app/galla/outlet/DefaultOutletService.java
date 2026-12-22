package app.galla.outlet;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.outlet.OutletSettings.*;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
class DefaultOutletService implements OutletService {
  private final OutletRepository repo; private final AuditLog audit; private final app.galla.subscription.PlanLimits limits;
  DefaultOutletService(OutletRepository repo, AuditLog audit, app.galla.subscription.PlanLimits limits) { this.repo = repo; this.audit = audit; this.limits = limits; }
  @Override @Transactional public View create(UUID t, UUID user, NewOutlet in) {
    limits.checkCanAddOutlet(t);
    var id = repo.create(t, in.name(), in.city(), in.phone());
    audit.record(AuditEvent.tenantUser(t, user, "OUTLET_CREATED", "outlet", id, java.util.Map.of("name", in.name().trim())));
    return get(t, id);
  }
  @Override public View get(UUID t, UUID id) { return repo.find(t, id).orElseThrow(() -> ApiException.notFound("Outlet")); }
  @Override @Transactional public View update(UUID t, UUID user, UUID id, Patch p) {
    if (Boolean.TRUE.equals(p.eodEmailEnabled())) {
      var cur = repo.find(t, id).orElseThrow(() -> ApiException.notFound("Outlet"));
      boolean hasTime = p.eodEmailTime() == null ? cur.eodEmailTime() != null : !p.eodEmailTime().isEmpty();
      if (!hasTime) throw new ApiException(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY, "EOD_TIME_REQUIRED", "Choose the time the end-of-day email should be sent");
    }
    if (p.gstin() != null || p.stateCode() != null || p.pan() != null) {
      var cur = repo.find(t, id).orElseThrow(() -> ApiException.notFound("Outlet"));
      String g = p.gstin() != null ? p.gstin() : cur.gstin(), sc = p.stateCode() != null ? p.stateCode() : cur.stateCode(), pan = p.pan() != null ? p.pan() : cur.pan();
      if (g != null && g.length() == 15) {
        if (sc != null && !sc.isEmpty() && !g.startsWith(sc)) throw new ApiException(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_GSTIN_FORMAT", "The first 2 digits of the GSTIN must match the state code");
        if (pan != null && !pan.isEmpty() && !g.substring(2, 12).equals(pan)) throw new ApiException(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_GSTIN_FORMAT", "The PAN inside the GSTIN does not match the PAN entered");
      }
    }
    var v = repo.update(t, id, p);
    if (v.isEmpty()) { if (repo.find(t, id).isEmpty()) throw ApiException.notFound("Outlet"); throw ApiException.conflict("STALE_VERSION", "Someone else changed these settings. Reload and try again."); }
    audit.record(AuditEvent.tenantUser(t, user, "OUTLET_UPDATED", "outlet", id, java.util.Map.of("name", v.get().name())));
    return v.get();
  }
}
