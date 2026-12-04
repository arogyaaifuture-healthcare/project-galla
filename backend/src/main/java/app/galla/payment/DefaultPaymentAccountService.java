package app.galla.payment;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.notify.EmailTemplates;
import app.galla.notify.NotificationService;
import app.galla.payment.PaymentAccountDtos.*;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Plan 21.4: only the owner changes accounts; every change is audited and emailed to the owners so a swapped UPI ID is noticed. */
@Service
class DefaultPaymentAccountService implements PaymentAccountService {
  private final PaymentAccountRepository repo; private final AuditLog audit; private final NotificationService notifications; private final Clock clock;
  DefaultPaymentAccountService(PaymentAccountRepository repo, AuditLog audit, NotificationService notifications, Clock clock) { this.repo = repo; this.audit = audit; this.notifications = notifications; this.clock = clock; }

  private static String clean(String s) { return s == null ? null : s.replaceAll("\\p{Cntrl}", "").trim(); }
  private static View hide(View v) { return new View(v.id(), v.outletId(), v.label(), null, null, v.qrMode(), v.isDefault(), v.active()); }
  private View load(UUID t, UUID id) { return repo.find(t, id).orElseThrow(() -> ApiException.notFound("Payment account")); }
  private void notifyOwners(UUID t, String what, View v, String change) {
    var vars = new HashMap<String, String>();
    vars.put("change", change); vars.put("label", v.label()); vars.put("upiId", v.vpa() == null ? "" : v.vpa()); vars.put("payee", v.payeeName() == null ? "" : v.payeeName()); vars.put("decidedAt", EmailTemplates.when(clock.instant()));
    notifications.emailOwners(t, "PAYMENT_ACCOUNT_CHANGED", vars, "pacct:" + v.id() + ":" + what + ":" + clock.millis());
  }
  private void log(UUID t, UUID user, String action, View v, Map<String, Object> extra) {
    var m = new HashMap<String, Object>(extra); m.put("label", v.label()); m.put("upiId", v.vpa());
    audit.record(AuditEvent.tenantUser(t, user, action, "payment_account", v.id(), m));
  }

  @Override @Transactional(readOnly = true) public List<View> list(UUID t, String role, UUID outlet) {
    if (!repo.outletExists(t, outlet)) throw ApiException.notFound("Outlet");
    var all = repo.list(t, outlet);
    return "OWNER".equals(role) ? all : all.stream().filter(View::active).map(DefaultPaymentAccountService::hide).toList();
  }

  @Override @Transactional public View add(UUID t, UUID user, In in) {
    if (!repo.outletExists(t, in.outletId())) throw ApiException.notFound("Outlet");
    boolean first = repo.activeCount(t, in.outletId()) == 0;
    var id = repo.insert(t, in.outletId(), clean(in.label()), in.vpa().trim(), clean(in.payeeName()), first || Boolean.TRUE.equals(in.makeDefault()));
    var v = load(t, id);
    log(t, user, "PAYMENT_ACCOUNT_ADDED", v, Map.of("default", v.isDefault()));
    notifyOwners(t, "added", v, "A UPI account was added");
    return v;
  }

  @Override @Transactional public View update(UUID t, UUID user, UUID id, Patch p) {
    var before = load(t, id);
    if (p.label() == null && p.vpa() == null && p.payeeName() == null && p.active() == null) throw new ApiException(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY, "NOTHING_TO_CHANGE", "Nothing to change");
    if (Boolean.FALSE.equals(p.active())) return deactivate(t, user, id);
    if (Boolean.TRUE.equals(p.active()) && !before.active()) repo.update(t, id, null, null, null, true);
    String label = clean(p.label()), payee = clean(p.payeeName());
    if ((label != null && label.isEmpty()) || (payee != null && payee.isEmpty())) throw new ApiException(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY, "BLANK_VALUE", "Label and payee name cannot be blank");
    repo.update(t, id, label, p.vpa() == null ? null : p.vpa().trim(), payee, null);
    var v = load(t, id);
    log(t, user, "PAYMENT_ACCOUNT_CHANGED", v, Map.of("oldUpiId", String.valueOf(before.vpa()), "wasActive", before.active()));
    notifyOwners(t, "changed", v, before.vpa() != null && !before.vpa().equals(v.vpa()) ? "The UPI ID changed from " + before.vpa() + " to " + v.vpa() : "A UPI account was changed");
    return v;
  }

  @Override @Transactional public View makeDefault(UUID t, UUID user, UUID id) {
    var v = load(t, id);
    if (!v.active()) throw ApiException.conflict("ACCOUNT_INACTIVE", "Switch the account on before making it the default");
    if (!v.isDefault()) {
      repo.makeDefault(t, v.outletId(), id); v = load(t, id);
      log(t, user, "PAYMENT_ACCOUNT_DEFAULT_CHANGED", v, Map.of());
      notifyOwners(t, "default", v, "The default UPI account was changed");
    }
    return v;
  }

  @Override @Transactional public View deactivate(UUID t, UUID user, UUID id) {
    var v = load(t, id);
    if (v.active()) {
      repo.deactivate(t, id); v = load(t, id);
      log(t, user, "PAYMENT_ACCOUNT_CHANGED", v, Map.of("switchedOff", true));
      notifyOwners(t, "off", v, "A UPI account was switched off");
    }
    return v;
  }
}
