package app.galla.centralmenu;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.centralmenu.CentralMenuDtos.*;
import app.galla.common.ApiException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

@Service
class DefaultCentralMenuService implements CentralMenuService {
  private final CentralMenuRepository repo; private final AuditLog audit; private final ObjectMapper om;
  DefaultCentralMenuService(CentralMenuRepository repo, AuditLog audit, ObjectMapper om) { this.repo = repo; this.audit = audit; this.om = om; }

  private CentralPublishResult run(UUID t, UUID user, CentralPublishIn in, boolean dry) {
    var mode = in.mode() == null ? "ADD_AND_UPDATE" : in.mode();
    var targets = in.targetOutletIds().stream().distinct().toList();
    if (targets.contains(in.sourceOutletId())) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "TARGET_IS_SOURCE", "The master outlet cannot be one of its own targets");
    repo.outletName(t, in.sourceOutletId()).orElseThrow(() -> ApiException.notFound("Master outlet"));
    var results = new ArrayList<CentralTargetResult>();
    repo.markPublishing();
    for (var o : targets) {
      var name = repo.outletName(t, o).orElseThrow(() -> ApiException.notFound("Target outlet"));
      var counts = repo.sync(t, in.sourceOutletId(), o, "ADD_AND_UPDATE".equals(mode), null);
      if (!dry) repo.touchVersion(t, o);
      results.add(new CentralTargetResult(o, name, counts));
    }
    if (dry) { TransactionAspectSupport.currentTransactionStatus().setRollbackOnly(); return new CentralPublishResult(true, mode, results, null); }
    String json; try { json = om.writeValueAsString(results); } catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    var id = repo.insertRun(t, in.sourceOutletId(), targets, mode, user, json);
    audit.record(AuditEvent.tenantUser(t, user, "MENU_PUBLISHED", "menu_publish_run", id, Map.of("source", in.sourceOutletId().toString(), "targets", targets.size(), "mode", mode)));
    return new CentralPublishResult(false, mode, results, id);
  }

  /** A preview runs the real publish and then rolls it back, so its counts are exactly what a publish would do. */
  @Override @Transactional public CentralPublishResult preview(UUID t, CentralPublishIn in) { return run(t, null, in, true); }
  @Override @Transactional public CentralPublishResult publish(UUID t, UUID user, CentralPublishIn in) { return run(t, user, in, false); }

  @Override public List<CentralRunView> runs(UUID t) {
    return repo.runs(t, 50).stream().map(r -> {
      try { return new CentralRunView(r.id(), r.sourceOutletId(), r.mode(), r.createdAt().toString(), om.readValue(r.summary(), new TypeReference<List<CentralTargetResult>>() {})); }
      catch (JsonProcessingException e) { return new CentralRunView(r.id(), r.sourceOutletId(), r.mode(), r.createdAt().toString(), List.of()); }
    }).toList();
  }
  @Override public List<CentralOverrideView> overrides(UUID t, UUID outlet) { repo.outletName(t, outlet).orElseThrow(() -> ApiException.notFound("Outlet")); return repo.overrides(t, outlet); }

  @Override @Transactional public CentralCounts reset(UUID t, UUID user, UUID item) {
    var info = repo.resetInfo(t, item).orElseThrow(() -> ApiException.notFound("Published menu item"));
    repo.markPublishing();
    repo.clearOverrides(t, item);
    var counts = repo.sync(t, info.sourceOutletId(), info.outletId(), true, item);
    repo.touchVersion(t, info.outletId());
    audit.record(AuditEvent.tenantUser(t, user, "MENU_ITEM_RESET_TO_MASTER", "menu_item", item, Map.of()));
    return counts;
  }
}
