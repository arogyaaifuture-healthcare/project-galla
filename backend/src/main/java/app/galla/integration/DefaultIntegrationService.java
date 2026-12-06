package app.galla.integration;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.integration.IntegrationDtos.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultIntegrationService implements IntegrationService {
  private final IntegrationRepository repo; private final IntegrationSecretBox box; private final AuditLog audit;
  DefaultIntegrationService(IntegrationRepository repo, IntegrationSecretBox box, AuditLog audit) { this.repo = repo; this.box = box; this.audit = audit; }
  private void log(UUID t, UUID user, String action, UUID id, Map<String, Object> data) { audit.record(AuditEvent.tenantUser(t, user, action, "integration_account", id, data)); }
  private static ApiException inUse() { return ApiException.conflict("INTEGRATION_STORE_IN_USE", "This store is already connected to an account"); }

  @Override public List<AccountView> accounts(UUID t, UUID outletId) {
    if (outletId != null && !repo.outletBelongsToTenant(t, outletId)) throw ApiException.notFound("Outlet");
    return repo.list(t, outletId);
  }
  @Override @Transactional public AccountView create(UUID t, UUID user, AccountIn in) {
    if (!repo.outletBelongsToTenant(t, in.outletId())) throw ApiException.notFound("Outlet");
    var cred = box.encrypt(in.credentials()); var hook = in.webhookSecret() == null ? null : box.encrypt(in.webhookSecret());
    UUID id;
    try { id = repo.insert(t, in.outletId(), in.provider(), in.kind() == null ? "AGGREGATOR" : in.kind(), in.displayName().trim(), in.externalStoreId().trim(), cred, hook); }
    catch (DuplicateKeyException e) { throw inUse(); }
    var v = repo.find(t, id).orElseThrow();
    log(t, user, "INTEGRATION_ACCOUNT_CREATED", id, Map.of("provider", v.provider(), "displayName", v.displayName(), "externalStoreId", v.externalStoreId(), "outletId", v.outletId().toString()));
    return v;
  }
  @Override @Transactional public AccountView update(UUID t, UUID user, UUID id, AccountPatch p) {
    var cur = repo.find(t, id).orElseThrow(() -> ApiException.notFound("Integration account"));
    var cred = p.credentials() == null ? null : box.encrypt(p.credentials()); var hook = p.webhookSecret() == null ? null : box.encrypt(p.webhookSecret());
    // New credentials need a fresh connection test, so the account goes back to PENDING; enabling a disabled account does the same.
    String status = null;
    if (Boolean.FALSE.equals(p.enabled())) status = "DISABLED";
    else if (Boolean.TRUE.equals(p.enabled()) && "DISABLED".equals(cur.status())) status = "PENDING";
    else if (cred != null && !"DISABLED".equals(cur.status())) status = "PENDING";
    try { repo.update(t, id, p.displayName() == null ? null : p.displayName().trim(), cred, hook, p.autoAccept(), p.acceptSlaSeconds(), p.storeOpen(), status, cred != null || "PENDING".equals(status)); }
    catch (DuplicateKeyException e) { throw inUse(); }
    var v = repo.find(t, id).orElseThrow();
    var changed = new ArrayList<String>();
    if (p.displayName() != null) changed.add("displayName"); if (cred != null) changed.add("credentials"); if (hook != null) changed.add("webhookSecret");
    if (p.autoAccept() != null) changed.add("autoAccept"); if (p.acceptSlaSeconds() != null) changed.add("acceptSlaSeconds"); if (p.storeOpen() != null) changed.add("storeOpen"); if (p.enabled() != null) changed.add("enabled");
    var data = new LinkedHashMap<String, Object>(); data.put("provider", v.provider()); data.put("changed", changed); data.put("status", v.status());
    log(t, user, "INTEGRATION_ACCOUNT_UPDATED", id, data);
    return v;
  }
}
