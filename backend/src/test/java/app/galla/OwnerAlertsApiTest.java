package app.galla;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import app.galla.alerts.OwnerAlertsService;
import app.galla.override.OverrideService;
import app.galla.whatsapp.WhatsappSender;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** S1: owner alerts and the daily owner summary, with a stand-in for Meta. */
@Import(OwnerAlertsApiTest.Fake.class)
@TestPropertySource(properties = { "galla.whatsapp.enabled=true", "galla.whatsapp.phone-number-id=123", "galla.whatsapp.token=tok", "galla.whatsapp.template=bill_invoice",
    "galla.whatsapp.digest-template=owner_digest", "galla.whatsapp.alert-template=owner_alert", "galla.jobs.enabled=false" })
class OwnerAlertsApiTest extends TenantApiBase {
  record Call(String to, String template, List<String> params) {}
  static final List<Call> calls = new LinkedList<>();
  static final LinkedList<WhatsappSender.Result> script = new LinkedList<>();
  @TestConfiguration static class Fake {
    @Bean @Primary WhatsappSender fakeSender() { return (to, t, l, p) -> { calls.add(new Call(to, t, p)); return script.isEmpty() ? WhatsappSender.Result.sent("wamid." + UUID.randomUUID()) : script.removeFirst(); }; }
  }
  @Autowired OwnerAlertsService svc; @Autowired OverrideService override;
  @BeforeEach void reset() { calls.clear(); script.clear(); jdbc.update("update owner_alert_sends set status='FAILED' where status in ('QUEUED','SENDING')"); }

  ResultActions put(Acct a, String url, Object body) throws Exception {
    return mvc.perform(MockMvcRequestBuilders.put(url).header("Authorization", "Bearer " + a.token()).contentType("application/json").content(json(body)));
  }
  Map<String, Object> settings(boolean alerts, boolean digest, int hour) {
    return Map.ofEntries(Map.entry("alertsEnabled", alerts), Map.entry("digestEnabled", digest), Map.entry("digestHour", hour), Map.entry("voidEnabled", true), Map.entry("voidAmount", "500"), Map.entry("discountEnabled", true),
        Map.entry("discountPercent", "25"), Map.entry("refundEnabled", true), Map.entry("refundAmount", "500"), Map.entry("cashEnabled", true), Map.entry("cashDifference", "100"));
  }
  /** A restaurant with one item priced {@code price}; returns the owner. */
  Acct shop(String price) throws Exception {
    var a = register(); override.setPin(a.tenant(), a.user(), "4821");
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Mains")).andExpect(status().isCreated()));
    id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Thali", "basePrice", price)).andExpect(status().isCreated()));
    jdbc.update("update outlets set prices_include_tax=false, round_off_mode='NONE', service_charge_percent=0 where id=?", a.outlet());
    return a;
  }
  UUID bill(Acct a, Object discount) throws Exception {
    var item = jdbc.queryForObject("select id from menu_items where outlet_id=? limit 1", UUID.class, a.outlet());
    var o = id(post(a, "/api/v1/orders", Map.of("outletId", a.outlet(), "orderType", "TAKEAWAY")).andExpect(status().isCreated()));
    post(a, "/api/v1/orders/" + o + "/items", Map.of("menuItemId", item, "quantity", "1")).andExpect(status().isCreated());
    return id(post(a, "/api/v1/orders/" + o + "/bills", discount).andExpect(status().isCreated()));
  }
  void voidBill(Acct a, UUID b) throws Exception { post(a, "/api/v1/bills/" + b + "/void", Map.of("reason", "Customer left the table")).andExpect(status().isOk()); }
  int outbox(Acct a, String template) { return jdbc.queryForObject("select count(*) from notification_outbox where tenant_id=? and template_code=?", Integer.class, a.tenant(), template); }
  int logged(Acct a, String kind) { return jdbc.queryForObject("select count(*) from owner_alert_log where tenant_id=? and kind=?", Integer.class, a.tenant(), kind); }
  void closedShift(Acct a, String variance) {
    jdbc.update("insert into cashier_shifts(tenant_id,outlet_id,cashier_id,business_date,status,closed_at,counted_cash,expected_cash,variance,closed_by) values (?,?,?,current_date,'CLOSED',now(),?::numeric + 1000,1000,?::numeric,?)",
        a.tenant(), a.outlet(), a.user(), variance, variance, a.user());
  }

  @Test void settingsAreOffByDefaultAndOnlyTheOwnerChangesThem() throws Exception {
    var a = shop("600"); var manager = staff(a, "MANAGER"); var cashier = staff(a, "CASHIER"); var url = "/api/v1/owner-alerts/settings?outletId=" + a.outlet();
    get(a, url).andExpect(status().isOk()).andExpect(jsonPath("$.settings.alertsEnabled").value(false)).andExpect(jsonPath("$.settings.digestHour").value(23)).andExpect(jsonPath("$.whatsappConnected").value(true)).andExpect(jsonPath("$.whatsappTemplates").value(true));
    put(a, url, settings(true, true, 22)).andExpect(status().isOk()).andExpect(jsonPath("$.settings.alertsEnabled").value(true)).andExpect(jsonPath("$.settings.digestHour").value(22));
    get(manager, url).andExpect(status().isOk());
    put(manager, url, settings(false, false, 20)).andExpect(status().isForbidden());
    get(cashier, url).andExpect(status().isForbidden());
    put(a, url, Map.of("alertsEnabled", true, "digestEnabled", false, "digestHour", 30, "voidAmount", "1", "discountPercent", "25", "refundAmount", "1", "cashDifference", "1")).andExpect(status().isBadRequest());
    get(register(), url).andExpect(status().isNotFound());                                               // someone else's restaurant is invisible
    assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='OWNER_ALERTS_CHANGED'", Integer.class, a.tenant()));
  }

  @Test void whatsappNeedsConsentAndAPhoneAndOnlyOwnersAndManagersCanBeChosen() throws Exception {
    var a = shop("600"); var manager = staff(a, "MANAGER"); var cashier = staff(a, "CASHIER");
    put(a, "/api/v1/owner-alerts/recipients", Map.of("people", List.of(Map.of("userId", a.user(), "emailOn", false, "whatsappOn", true, "consent", false)))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("CONSENT_REQUIRED"));
    put(a, "/api/v1/owner-alerts/recipients", Map.of("people", List.of(Map.of("userId", a.user(), "emailOn", false, "whatsappOn", true, "consent", true)))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PHONE_REQUIRED"));
    put(a, "/api/v1/owner-alerts/recipients", Map.of("people", List.of(Map.of("userId", cashier.user(), "emailOn", true, "whatsappOn", false, "consent", false)))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("NOT_A_RECIPIENT"));
    jdbc.update("update users set phone='9876543210' where id=?", a.user());
    put(a, "/api/v1/owner-alerts/recipients", Map.of("people", List.of(Map.of("userId", a.user(), "emailOn", true, "whatsappOn", true, "consent", true), Map.of("userId", manager.user(), "emailOn", true, "whatsappOn", false, "consent", false))))
        .andExpect(status().isOk()).andExpect(jsonPath("$.configured").value(true)).andExpect(jsonPath("$.people.length()").value(2));
    assertEquals("+919876543210", jdbc.queryForObject("select whatsapp_phone from owner_alert_recipients where user_id=?", String.class, a.user()));
    assertNotNull(jdbc.queryForObject("select whatsapp_consent_at from owner_alert_recipients where user_id=?", Object.class, a.user()));
    put(manager, "/api/v1/owner-alerts/recipients", Map.of("people", List.of())).andExpect(status().isForbidden());
    put(a, "/api/v1/owner-alerts/recipients", Map.of("people", List.of())).andExpect(status().isOk()).andExpect(jsonPath("$.configured").value(false));
    assertEquals(0, jdbc.queryForObject("select count(*) from owner_alert_recipients where tenant_id=?", Integer.class, a.tenant()));
  }

  @Test void bigVoidRaisesOneAlertOnceAndSmallOnesAreIgnored() throws Exception {
    var a = shop("600"); var small = shop("100");
    voidBill(small, bill(small, Map.of())); put(small, "/api/v1/owner-alerts/settings?outletId=" + small.outlet(), settings(true, false, 23)).andExpect(status().isOk());
    voidBill(a, bill(a, Map.of()));
    assertEquals(0, svc.runAlerts(), "alerts are off, so nothing is raised for the big void yet");
    put(a, "/api/v1/owner-alerts/settings?outletId=" + a.outlet(), settings(true, false, 23)).andExpect(status().isOk());
    assertTrue(svc.runAlerts() >= 1);
    assertEquals(1, logged(a, "VOID")); assertEquals(0, logged(small, "VOID"), "below the amount");
    assertEquals(1, outbox(a, "OWNER_ALERT"), "no one was chosen, so the owner gets an email");
    svc.runAlerts(); assertEquals(1, logged(a, "VOID")); assertEquals(1, outbox(a, "OWNER_ALERT"), "the same void is never alerted twice");
    assertEquals(0, jdbc.queryForObject("select count(*) from owner_alert_log where tenant_id=?", Integer.class, small.tenant()), "another restaurant's events never reach this one");
  }

  @Test void bigDiscountAndCashDifferenceAreAlertedAndTinyOnesAreNot() throws Exception {
    var a = shop("600"); put(a, "/api/v1/owner-alerts/settings?outletId=" + a.outlet(), settings(true, false, 23)).andExpect(status().isOk());
    bill(a, Map.of("discountType", "PERCENT", "discountValue", "10", "discountReason", "Regular guest"));
    bill(a, Map.of("discountType", "PERCENT", "discountValue", "50", "discountReason", "Owner call"));
    closedShift(a, "-30.00"); closedShift(a, "-120.00"); closedShift(a, "0.00");
    svc.runAlerts();
    assertEquals(1, logged(a, "DISCOUNT")); assertEquals(1, logged(a, "CASH"));
    assertTrue(jdbc.queryForObject("select summary from owner_alert_log where tenant_id=? and kind='CASH'", String.class, a.tenant()).contains("short by"));
  }

  @Test void aFloodIsCappedAndHeldBackWithOneNotice() throws Exception {
    var a = shop("600"); put(a, "/api/v1/owner-alerts/settings?outletId=" + a.outlet(), settings(true, false, 23)).andExpect(status().isOk());
    for (int i = 0; i < 13; i++) closedShift(a, "-" + (200 + i) + ".00");
    assertEquals(10, svc.runAlerts());
    assertEquals(13, logged(a, "CASH"), "every event is logged, so none repeats later");
    assertEquals(1, logged(a, "CAP"));
    assertEquals(11, outbox(a, "OWNER_ALERT"), "ten alerts and one notice that more were held back");
    assertEquals(0, svc.runAlerts());
  }

  @Test void dailySummaryGoesOncePerDayAtTheChosenHour() throws Exception {
    var a = shop("600"); var hour = jdbc.queryForObject("select extract(hour from now() at time zone (select timezone from outlets where id=?))::int", Integer.class, a.outlet());
    var b = bill(a, Map.of()); post(a, "/api/v1/bills/" + b + "/payments", Map.of("method", "CASH", "amount", "600.00", "tenderedAmount", "600.00")).andExpect(status().isCreated());
    put(a, "/api/v1/owner-alerts/settings?outletId=" + a.outlet(), settings(true, true, hour)).andExpect(status().isOk());
    assertEquals(1, svc.runDigests()); assertEquals(0, svc.runDigests());
    assertEquals(1, outbox(a, "OWNER_DIGEST"));
    var payload = jdbc.queryForObject("select payload::text from notification_outbox where tenant_id=? and template_code='OWNER_DIGEST'", String.class, a.tenant());
    assertTrue(payload.contains("600.00"), "uses the same figures as the day report: " + payload);
    var other = shop("600"); put(other, "/api/v1/owner-alerts/settings?outletId=" + other.outlet(), settings(true, true, (hour + 5) % 24)).andExpect(status().isOk());
    assertEquals(0, svc.runDigests(), "not yet time for that restaurant");
  }

  @Test void whatsappAlertsQueueOnlyForConsentingPeopleAndRetryThenSend() throws Exception {
    var a = shop("600"); jdbc.update("update users set phone='9876543210' where id=?", a.user());
    put(a, "/api/v1/owner-alerts/settings?outletId=" + a.outlet(), settings(true, false, 23)).andExpect(status().isOk());
    put(a, "/api/v1/owner-alerts/recipients", Map.of("people", List.of(Map.of("userId", a.user(), "emailOn", false, "whatsappOn", true, "consent", true)))).andExpect(status().isOk());
    closedShift(a, "-250.00"); svc.runAlerts();
    assertEquals(0, outbox(a, "OWNER_ALERT"), "email is off for this person");
    assertEquals(1, jdbc.queryForObject("select count(*) from owner_alert_sends where tenant_id=? and status='QUEUED'", Integer.class, a.tenant()));
    script.add(WhatsappSender.Result.retryLater("busy"));
    assertEquals(0, svc.dispatchWhatsapp());
    assertEquals("QUEUED", jdbc.queryForObject("select status from owner_alert_sends where tenant_id=?", String.class, a.tenant()));
    jdbc.update("update owner_alert_sends set next_attempt_at=now() where tenant_id=?", a.tenant());
    assertEquals(1, svc.dispatchWhatsapp());
    assertEquals(2, calls.size()); var c = calls.get(1);
    assertEquals("+919876543210", c.to()); assertEquals("owner_alert", c.template()); assertEquals(4, c.params().size());
    assertTrue(c.params().stream().noneMatch(p -> p.contains("\n")), "Meta rejects line breaks inside a variable");
    assertEquals("SENT", jdbc.queryForObject("select status from owner_alert_sends where tenant_id=?", String.class, a.tenant()));
  }

  @Test void testMessageGoesToTheCallerOnly() throws Exception {
    var a = shop("600"); var url = "/api/v1/owner-alerts/test?outletId=" + a.outlet();
    post(a, url, Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.emails").value(1));
    assertEquals(1, outbox(a, "OWNER_ALERT"));
    post(staff(a, "MANAGER"), url, Map.of()).andExpect(status().isForbidden());
    post(register(), url, Map.of()).andExpect(status().isNotFound());
    assertEquals(1, outbox(a, "OWNER_ALERT"));
  }
}
