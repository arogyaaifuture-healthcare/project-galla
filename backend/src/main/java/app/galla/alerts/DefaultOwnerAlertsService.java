package app.galla.alerts;

import app.galla.alerts.AlertsDtos.*;
import app.galla.alerts.AlertsRepository.Event;
import app.galla.alerts.AlertsRepository.Person;
import app.galla.alerts.AlertsRepository.RecipientRow;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.common.BusinessDate;
import app.galla.notify.EmailTemplates;
import app.galla.notify.NotificationService;
import app.galla.reporting.ReportsService;
import app.galla.whatsapp.PhoneNumbers;
import app.galla.whatsapp.WhatsappGateway;
import java.time.Clock;
import java.time.Instant;
import java.time.Duration;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultOwnerAlertsService implements OwnerAlertsService {
  private static final Logger log = LoggerFactory.getLogger(DefaultOwnerAlertsService.class);
  /** At most this many alerts of one kind per restaurant per hour; the rest are logged as held back, with one notice. */
  static final int HOURLY_CAP = 10;
  static final int MAX_ATTEMPTS = 5;
  private static final Duration LOOKBACK = Duration.ofHours(2);
  private final AlertsRepository repo; private final NotificationService notifications; private final WhatsappGateway wa; private final ReportsService reports; private final AuditLog audit; private final Clock clock; private final String publicUrl;
  DefaultOwnerAlertsService(AlertsRepository repo, NotificationService notifications, WhatsappGateway wa, ReportsService reports, AuditLog audit, Clock clock, @Value("${galla.public-url}") String publicUrl) {
    this.repo = repo; this.notifications = notifications; this.wa = wa; this.reports = reports; this.audit = audit; this.clock = clock; this.publicUrl = publicUrl.endsWith("/") ? publicUrl.substring(0, publicUrl.length() - 1) : publicUrl;
  }
  private boolean templates() { return !wa.digestTemplate().isEmpty() && !wa.alertTemplate().isEmpty(); }
  private void requireOutlet(UUID t, UUID o) { if (!repo.outletExists(t, o)) throw ApiException.notFound("Outlet"); }
  private static String oneLine(String s) { return s == null ? "" : s.replaceAll("[\\r\\n\\t]+", " ").replaceAll(" {2,}", " ").trim(); }
  private static String mask(String phone) { return phone == null || phone.length() < 6 ? "" : phone.substring(0, 3) + "••••" + phone.substring(phone.length() - 2); }

  @Override public SettingsView settings(UUID t, UUID o) { requireOutlet(t, o); return new SettingsView(repo.settings(t, o), wa.connected(), templates()); }
  @Override @Transactional public SettingsView saveSettings(UUID t, UUID user, UUID o, SettingsIn in) {
    requireOutlet(t, o);
    repo.saveSettings(t, user, o, in);
    audit.record(AuditEvent.tenantUser(t, user, "OWNER_ALERTS_CHANGED", "outlet", o, Map.of("alerts", in.alertsEnabled(), "digest", in.digestEnabled(), "digestHour", in.digestHour())));
    return settings(t, o);
  }

  private PersonView view(Person p) {
    var phone = PhoneNumbers.normalize(p.phone(), "IN");
    return new PersonView(p.userId(), p.name(), p.role(), p.email(), p.emailOn(), p.whatsappOn(), p.consentAt() != null, phone.valid(), mask(p.whatsappPhone() != null ? p.whatsappPhone() : phone.e164()));
  }
  @Override public RecipientsView recipients(UUID t) {
    var people = repo.people(t);
    return new RecipientsView(people.stream().anyMatch(Person::configured), wa.connected(), templates(), people.stream().map(this::view).toList());
  }
  @Override @Transactional public RecipientsView saveRecipients(UUID t, UUID user, RecipientsIn in) {
    var eligible = new HashMap<UUID, Person>(); for (var p : repo.people(t)) eligible.put(p.userId(), p);
    var country = repo.countryOf(t); var now = clock.instant(); var rows = new ArrayList<RecipientRow>(); var seen = new java.util.HashSet<UUID>();
    for (var x : in.people()) {
      var p = eligible.get(x.userId());
      if (p == null) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "NOT_A_RECIPIENT", "Only active owners and managers of this restaurant can receive alerts.");
      if (!seen.add(x.userId())) continue;
      if (!x.emailOn() && !x.whatsappOn()) continue;
      Instant consent = null; String phone = null;
      if (x.whatsappOn()) {
        if (!x.consent()) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "CONSENT_REQUIRED", p.name() + " must agree to receive WhatsApp messages before they can be switched on.");
        var n = PhoneNumbers.normalize(p.phone(), country);
        if (!n.valid()) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PHONE_REQUIRED", "Add a valid mobile number for " + p.name() + " in Staff first.");
        phone = n.e164(); consent = p.consentAt() != null ? p.consentAt() : now;
      }
      rows.add(new RecipientRow(x.userId(), x.emailOn(), x.whatsappOn(), consent, phone));
    }
    repo.replaceRecipients(t, rows);
    audit.record(AuditEvent.tenantUser(t, user, "OWNER_ALERT_RECIPIENTS_CHANGED", "tenant", t, Map.of("people", rows.size())));
    return recipients(t);
  }
  @Override public List<LogRow> log(UUID t) { return repo.recentLog(t, 20); }

  /** Sends one notice to the chosen people (or, when none were chosen, to every owner by email). */
  private int[] deliver(UUID t, String kind, String key, Map<String, String> vars, String template, String waTemplate, List<String> waParams) {
    int emails = 0, whats = 0;
    var chosen = repo.people(t).stream().filter(Person::configured).toList();
    if (chosen.isEmpty()) return new int[] {notifications.emailOwners(t, template, vars, key), 0};
    for (var p : chosen) {
      if (p.emailOn() && p.email() != null && !p.email().isBlank()) emails += notifications.emailAddresses(t, List.of(p.email()), template, vars, key);
      if (p.whatsappOn() && p.consentAt() != null && p.whatsappPhone() != null && wa.connected() && !waTemplate.isEmpty() && repo.queueWhatsapp(t, p.userId(), kind, p.whatsappPhone(), waParams, key + ":" + p.userId())) whats++;
    }
    return new int[] {emails, whats};
  }
  private static String label(String kind) {
    return switch (kind) { case "VOID" -> "Bill voided"; case "DISCOUNT" -> "Big discount"; case "REFUND" -> "Refund given"; case "CASH" -> "Cash difference"; case "CAP" -> "Alerts held back"; case "OWN_WAIT" -> "Own-link order waiting"; case "REPEAT_VOID" -> "Many voids"; case "ONLINE_WAIT" -> "Online order waiting"; default -> "Alert"; };
  }
  private void raise(UUID t, UUID o, String kind, String key, String summary, String outletName) {
    var vars = new HashMap<String, String>();
    vars.put("outlet", outletName); vars.put("kind", label(kind)); vars.put("summary", summary);
    deliver(t, "ALERT", "oa:" + key, vars, "OWNER_ALERT", wa.alertTemplate(), List.of(oneLine(outletName), label(kind), oneLine(summary), publicUrl));
  }

  @Override public int runAlerts() {
    var now = clock.instant(); int raised = 0;
    for (Event e : repo.newEvents(now.minus(LOOKBACK))) {
      try {
        int before = repo.logCount(e.tenantId(), e.kind(), now.minus(Duration.ofHours(1)));
        var held = before >= HOURLY_CAP;
        if (!repo.logIfNew(e.tenantId(), e.outletId(), e.kind(), e.key(), held ? "(held back) " + e.summary() : e.summary())) continue;
        var name = repo.outletFacts(e.tenantId(), e.outletId()).map(AlertsRepository.OutletFacts::name).orElse("your restaurant");
        if (held) {
          if (before == HOURLY_CAP) {
            var hour = String.valueOf(now.getEpochSecond() / 3600);
            var msg = "More " + label(e.kind()).toLowerCase() + " alerts happened this hour. To avoid flooding you, only the first " + HOURLY_CAP + " were sent. Open Reports to see them all.";
            if (repo.logIfNew(e.tenantId(), e.outletId(), "CAP", "cap:" + e.kind() + ":" + e.tenantId() + ":" + hour, msg)) raise(e.tenantId(), e.outletId(), "CAP", "cap:" + e.kind() + ":" + e.tenantId() + ":" + hour, msg, name);
          }
          continue;
        }
        raise(e.tenantId(), e.outletId(), e.kind(), e.key(), e.summary(), name); raised++;
      } catch (RuntimeException ex) { log.error("Owner alert {} failed", e.key(), ex); }
    }
    return raised;
  }

  private static String money(String sym, String v) { return sym + (v == null ? "0.00" : v); }
  @Override public int runDigests() {
    var now = clock.instant(); int raised = 0;
    for (var c : repo.digestOutlets()) {
      try {
        var zone = ZoneId.of(c.timezone()); var local = now.atZone(zone); int h = local.getHour();
        if (h < c.digestHour() || h > c.digestHour() + 2) continue;            // within three hours of the chosen time, so a short restart still sends it
        var date = BusinessDate.of(now, zone, c.dayStartHour());
        var at = local.withHour(c.digestHour()).withMinute(0).withSecond(0).withNano(0);
        if (!BusinessDate.of(at.toInstant(), zone, c.dayStartHour()).equals(date)) continue;   // never a summary for a day that has just begun
        var key = "digest:" + c.outletId() + ":" + date;
        if (!repo.logIfNew(c.tenantId(), c.outletId(), "DIGEST", key, "Daily summary for " + date + " sent")) continue;
        var d = reports.daily(c.tenantId(), c.outletId(), date.toString()); var s = c.currencySymbol();
        var vars = new HashMap<String, String>();
        vars.put("outlet", c.name()); vars.put("date", date.toString());
        vars.put("sales", money(s, d.sales().grandTotal())); vars.put("bills", String.valueOf(d.bills().count())); vars.put("paid", String.valueOf(d.bills().paidCount())); vars.put("unpaid", String.valueOf(d.bills().unpaidCount()));
        vars.put("collected", money(s, d.collected())); vars.put("outstanding", money(s, d.outstanding())); vars.put("discounts", money(s, d.sales().discounts()));
        vars.put("voids", d.bills().voidedCount() + " (" + money(s, d.bills().voidedAmount()) + ")");
        vars.put("creditNotes", d.extras().creditNotes() + " (" + money(s, d.extras().creditNoteTotal()) + ")");
        vars.put("cashDifference", money(s, repo.cashDifference(c.tenantId(), c.outletId(), date).toPlainString()));
        vars.put("methods", EmailTemplates.rows(d.byPaymentMethod().stream().map(m -> new String[] {m.method(), money(s, m.amount())}).toList()));
        vars.put("topItems", EmailTemplates.rows(d.topItems().stream().limit(3).map(i -> new String[] {i.name(), i.quantity(), money(s, i.amount())}).toList()));
        var line = "Sales " + vars.get("sales") + " · " + vars.get("bills") + " bills · Collected " + vars.get("collected") + " · Discounts " + vars.get("discounts") + " · Voids " + vars.get("voids");
        deliver(c.tenantId(), "DIGEST", "od:" + key, vars, "OWNER_DIGEST", wa.digestTemplate(), List.of(oneLine(c.name()) + " " + date, oneLine(line), publicUrl)); raised++;
      } catch (RuntimeException ex) { log.error("Owner digest for outlet {} failed", c.outletId(), ex); }
    }
    return raised;
  }

  @Override @Transactional public TestOut test(UUID t, UUID user, UUID o) {
    requireOutlet(t, o);
    var p = repo.person(t, user).orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "NOT_A_RECIPIENT", "Only an active owner or manager can send a test."));
    var name = repo.outletFacts(t, o).map(AlertsRepository.OutletFacts::name).orElse("your restaurant");
    var stamp = String.valueOf(clock.millis());
    var vars = new HashMap<String, String>();
    vars.put("outlet", name); vars.put("kind", "Test alert"); vars.put("summary", "This is a test. If you can read it, alerts reach you. Nothing is wrong.");
    int emails = p.email() == null || p.email().isBlank() ? 0 : notifications.emailAddresses(t, List.of(p.email()), "OWNER_ALERT", vars, "oa-test:" + user + ":" + stamp);
    int whats = 0; String note = emails > 0 ? "Test email queued." : "No email address on file.";
    if (p.whatsappOn() && p.consentAt() != null && p.whatsappPhone() != null) {
      if (!wa.connected() || wa.alertTemplate().isEmpty()) note += " WhatsApp is not connected on the server yet, so no WhatsApp test was sent.";
      else if (repo.queueWhatsapp(t, user, "TEST", p.whatsappPhone(), List.of(oneLine(name), "Test alert", "This is a test. Nothing is wrong.", publicUrl), "oa-test-wa:" + user + ":" + stamp)) { whats = 1; note += " Test WhatsApp queued."; }
    } else note += " WhatsApp is off for you.";
    audit.record(AuditEvent.tenantUser(t, user, "OWNER_ALERT_TEST", "outlet", o, Map.of("emails", emails, "whatsapp", whats)));
    return new TestOut(emails, whats, note);
  }

  @Override public int dispatchWhatsapp() {
    if (!wa.connected()) return 0;
    int sent = 0;
    for (var m : repo.claimDue(20, clock.instant())) {
      var template = "DIGEST".equals(m.kind()) ? wa.digestTemplate() : wa.alertTemplate();
      if (template.isEmpty()) { repo.markFailed(m.id(), "No approved template is set for " + m.kind()); continue; }
      var r = wa.send(m.phone(), template, m.params());
      if (r.ok()) { repo.markSent(m.id(), r.messageId(), clock.instant()); sent++; }
      else if (r.retry() && m.attempts() < MAX_ATTEMPTS) repo.markRetry(m.id(), r.error(), clock.instant().plus(Duration.ofMinutes(Math.min(60, 1L << m.attempts()))));
      else { repo.markFailed(m.id(), r.error()); log.warn("Owner WhatsApp message {} failed: {}", m.id(), r.error()); }
    }
    return sent;
  }
}
