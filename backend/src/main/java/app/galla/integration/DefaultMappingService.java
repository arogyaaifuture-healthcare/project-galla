package app.galla.integration;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.integration.MappingDtos.*;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultMappingService implements MappingService {
  private final MappingRepository repo; private final OrderInboxService inbox; private final AuditLog audit;
  DefaultMappingService(MappingRepository repo, OrderInboxService inbox, AuditLog audit) { this.repo = repo; this.inbox = inbox; this.audit = audit; }
  private static ApiException invalid(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }
  private UUID outletOf(UUID t, UUID accountId) { return repo.accountOutlet(t, accountId).orElseThrow(() -> ApiException.notFound("Integration account")); }

  @Override public List<MappingView> mappings(UUID t, UUID accountId) { outletOf(t, accountId); return repo.list(t, accountId); }
  @Override public List<NeededView> needed(UUID t, UUID accountId) { outletOf(t, accountId); return repo.needed(t, accountId); }

  @Override @Transactional public MappingView save(UUID t, UUID user, MappingIn in) {
    var outlet = outletOf(t, in.accountId());
    if ("MAPPED".equals(in.status())) {
      if (in.menuItemId() == null) throw invalid("MENU_ITEM_REQUIRED", "Choose the Galla item this platform item should become");
      if (!repo.menuItemExists(t, outlet, in.menuItemId())) throw ApiException.notFound("Menu item");
      if (in.itemVariantId() != null && !repo.variantBelongs(t, in.menuItemId(), in.itemVariantId())) throw ApiException.notFound("Variant");
    } else if (in.menuItemId() != null || in.itemVariantId() != null) throw invalid("IGNORED_HAS_NO_ITEM", "An ignored line is not linked to a Galla item");
    var variantKey = in.externalVariantId() == null ? "" : in.externalVariantId().trim();
    var name = in.externalName() == null || in.externalName().isBlank() ? null : in.externalName().trim();
    var id = repo.upsert(t, in.accountId(), in.externalItemId().trim(), variantKey, name, in.status(), in.menuItemId(), in.itemVariantId(), user);
    int changed = inbox.reevaluate(in.accountId());
    var data = new LinkedHashMap<String, Object>(); data.put("accountId", in.accountId().toString()); data.put("externalItemId", in.externalItemId().trim()); data.put("variant", variantKey); data.put("status", in.status()); data.put("ordersRechecked", changed);
    audit.record(AuditEvent.tenantUser(t, user, "ITEM_MAPPING_SAVED", "item_mapping", id, data));
    return repo.find(t, id).orElseThrow();
  }
  @Override @Transactional public void delete(UUID t, UUID user, UUID id) {
    var cur = repo.find(t, id).orElseThrow(() -> ApiException.notFound("Mapping"));
    repo.delete(t, id);
    int changed = inbox.reevaluate(cur.accountId());
    var data = new LinkedHashMap<String, Object>(); data.put("accountId", cur.accountId().toString()); data.put("externalItemId", cur.externalItemId()); data.put("variant", cur.externalVariantId()); data.put("ordersRechecked", changed);
    audit.record(AuditEvent.tenantUser(t, user, "ITEM_MAPPING_REMOVED", "item_mapping", id, data));
  }
}
