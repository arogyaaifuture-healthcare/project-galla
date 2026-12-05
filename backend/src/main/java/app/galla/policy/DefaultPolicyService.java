package app.galla.policy;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.policy.PolicyDtos.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultPolicyService implements PolicyService {
  static final List<String> ROLES = List.of("OWNER", "MANAGER", "CASHIER", "CAPTAIN", "KITCHEN", "RIDER", "INVENTORY");
  static final List<String> PERMISSIONS = List.of("OPEN_ITEM");
  /** Starting lists the owner can edit; nothing is hard-coded after the first read. */
  static final Map<String, List<String[]>> DEFAULTS = Map.of(
      "NC", List.of(new String[] {"STAFF_MEAL", "Staff meal"}, new String[] {"OWNER_GUEST", "Owner's guest"}, new String[] {"SERVICE_RECOVERY", "Service recovery"}, new String[] {"MARKETING", "Marketing or tasting"}),
      "REFUND", List.of(new String[] {"WRONG_ITEM", "Wrong item served"}, new String[] {"QUALITY_ISSUE", "Food quality issue"}, new String[] {"BILLING_ERROR", "Billing error"}, new String[] {"CUSTOMER_REQUEST", "Customer request"}),
      "CASH_MOVEMENT", List.of(new String[] {"PETTY_CASH", "Petty cash"}, new String[] {"SUPPLIER_PAYMENT", "Supplier payment"}, new String[] {"BANK_DEPOSIT", "Moved to safe or bank"}, new String[] {"CHANGE_FLOAT", "Change float"}),
      "CREDIT_ADJUSTMENT", List.of(new String[] {"WRITE_OFF", "Written off"}, new String[] {"DATA_CORRECTION", "Correction of a wrong entry"}, new String[] {"GOODWILL", "Goodwill discount on dues"}));

  private final PolicyRepository repo; private final AuditLog audit;
  DefaultPolicyService(PolicyRepository repo, AuditLog audit) { this.repo = repo; this.audit = audit; }
  private void log(UUID t, UUID user, String action, String type, UUID id, Map<String, Object> data) { audit.record(AuditEvent.tenantUser(t, user, action, type, id, data)); }

  @Override @Transactional public List<ReasonCodeView> reasonCodes(UUID t, String kind) {
    if (kind != null && !DEFAULTS.containsKey(kind)) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "Unknown reason code kind");
    var kinds = kind == null ? new ArrayList<>(DEFAULTS.keySet()) : List.of(kind);
    for (var k : kinds) seed(t, k);
    var all = new ArrayList<ReasonCodeView>();
    for (var k : kinds.stream().sorted().toList()) all.addAll(repo.reasonCodes(t, k));
    return all;
  }
  private void seed(UUID t, String kind) {
    if (repo.countReasonCodes(t, kind) > 0) return;
    try { for (var d : DEFAULTS.get(kind)) repo.insertReasonCode(t, kind, d[0], d[1]); } catch (DuplicateKeyException ignored) { /* another request seeded it first */ }
  }
  @Override @Transactional public ReasonCodeView createReasonCode(UUID t, UUID user, ReasonCodeIn in) {
    seed(t, in.kind());
    try { repo.insertReasonCode(t, in.kind(), in.code(), in.label().trim()); }
    catch (DuplicateKeyException e) { throw ApiException.conflict("REASON_CODE_EXISTS", "This reason code already exists"); }
    var v = repo.reasonCodes(t, in.kind()).stream().filter(r -> r.code().equals(in.code())).findFirst().orElseThrow();
    log(t, user, "REASON_CODE_CREATED", "reason_code", v.id(), Map.of("kind", v.kind(), "code", v.code(), "label", v.label()));
    return v;
  }
  @Override @Transactional public ReasonCodeView updateReasonCode(UUID t, UUID user, UUID id, ReasonCodePatch p) {
    var cur = repo.reasonCode(t, id).orElseThrow(() -> ApiException.notFound("Reason code"));
    repo.updateReasonCode(t, id, p.label() == null ? null : p.label().trim(), p.active());
    var v = repo.reasonCode(t, id).orElseThrow();
    log(t, user, "REASON_CODE_UPDATED", "reason_code", id, Map.of("kind", cur.kind(), "code", cur.code(), "label", v.label(), "active", v.active()));
    return v;
  }
  @Override public boolean isActiveReason(UUID t, String kind, String code) {
    return code != null && reasonCodes(t, kind).stream().anyMatch(r -> r.code().equals(code) && r.active());
  }

  private static boolean builtIn(String role, String permission) { return "OPEN_ITEM".equals(permission) && ("OWNER".equals(role) || "MANAGER".equals(role)); }
  @Override public List<PermissionView> permissions(UUID t, UUID o) {
    if (!repo.outletBelongsToTenant(t, o)) throw ApiException.notFound("Outlet");
    var stored = repo.storedPermissions(t, o); var out = new ArrayList<PermissionView>();
    for (var p : PERMISSIONS) for (var r : ROLES) {
      var s = stored.stream().filter(x -> x.role().equals(r) && x.permission().equals(p)).findFirst();
      out.add(s.isPresent() ? s.get() : new PermissionView(r, p, builtIn(r, p), false));
    }
    return out;
  }
  @Override @Transactional public List<PermissionView> savePermissions(UUID t, UUID user, UUID o, PermissionsIn in) {
    if (!repo.outletBelongsToTenant(t, o)) throw ApiException.notFound("Outlet");
    for (var p : in.permissions()) {
      if ("OWNER".equals(p.role()) && !p.allowed()) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "OWNER_ALWAYS_ALLOWED", "The owner cannot be blocked from anything");
      repo.savePermission(t, o, p.role(), p.permission(), p.allowed());
      log(t, user, "ROLE_PERMISSION_CHANGED", "outlet", o, Map.of("role", p.role(), "permission", p.permission(), "allowed", p.allowed()));
    }
    return permissions(t, o);
  }
  @Override public boolean allowed(UUID t, UUID o, String role, String permission) {
    return permissions(t, o).stream().filter(p -> p.role().equals(role) && p.permission().equals(permission)).map(PermissionView::allowed).findFirst().orElse(false);
  }
}
