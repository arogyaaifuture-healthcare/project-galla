package app.galla;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import app.galla.whatsapp.WhatsappSendService;
import app.galla.whatsapp.WhatsappSender;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** H7: automatic WhatsApp bill, with a stand-in for Meta. */
@Import(WhatsappAutoSendApiTest.Fake.class)
@TestPropertySource(properties = { "galla.whatsapp.enabled=true", "galla.whatsapp.phone-number-id=123", "galla.whatsapp.token=tok", "galla.whatsapp.template=bill_invoice",
    "galla.whatsapp.app-secret=s3cret", "galla.whatsapp.verify-token=vt", "galla.whatsapp.digest-template=owner_digest", "galla.whatsapp.alert-template=owner_alert", "galla.jobs.enabled=false" })
class WhatsappAutoSendApiTest extends TenantApiBase {
  static final String SENTENCE = "Customer agrees to receive this bill on WhatsApp from Spice.";
  record Call(String to, String template, String lang, List<String> params) {}
  static final List<Call> calls = new ArrayList<>();
  static final LinkedList<WhatsappSender.Result> script = new LinkedList<>();
  @TestConfiguration static class Fake {
    @Bean @Primary WhatsappSender fakeSender() { return (to, t, l, p) -> { calls.add(new Call(to, t, l, p)); return script.isEmpty() ? WhatsappSender.Result.sent("wamid." + UUID.randomUUID()) : script.removeFirst(); }; }
  }
  @Autowired WhatsappSendService svc;
  @BeforeEach void reset() { calls.clear(); script.clear(); jdbc.update("update whatsapp_bill_sends set next_attempt_at = now() + interval '1 day' where status in ('QUEUED','SENDING')"); }

  UUID bill(Acct a) throws Exception {
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Mains")).andExpect(status().isCreated()));
    var item = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Paneer", "basePrice", "200.00")).andExpect(status().isCreated()));
    var o = id(post(a, "/api/v1/orders", Map.of("outletId", a.outlet(), "orderType", "TAKEAWAY")).andExpect(status().isCreated()));
    post(a, "/api/v1/orders/" + o + "/items", Map.of("menuItemId", item, "quantity", "2")).andExpect(status().isCreated());
    return id(post(a, "/api/v1/orders/" + o + "/bills", Map.of("customerName", "Ravi", "customerPhone", "9876543210")).andExpect(status().isCreated()));
  }
  void autoOn(Acct a) throws Exception {
    mvc.perform(MockMvcRequestBuilders.put("/api/v1/outlets/" + a.outlet() + "/whatsapp-auto").header("Authorization", "Bearer " + a.token()).contentType("application/json").content(json(Map.of("enabled", true))))
        .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(true)).andExpect(jsonPath("$.autoSend").value(true));
  }
  Map<String, Object> in(boolean consent) { return Map.of("phone", "98765 43210", "consentConfirmed", consent, "statementShown", SENTENCE, "allowLandline", false); }
  String sig(String body) throws Exception {
    var mac = Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec("s3cret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    return "sha256=" + HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
  }
  org.springframework.test.web.servlet.ResultActions hook(String id, String status) throws Exception {
    var body = "{\"entry\":[{\"changes\":[{\"value\":{\"statuses\":[{\"id\":\"" + id + "\",\"status\":\"" + status + "\"}]}}]}]}";
    return mvc.perform(MockMvcRequestBuilders.post("/api/v1/public/whatsapp/webhook").contentType("application/json").content(body).header("X-Hub-Signature-256", sig(body)));
  }
  String statusOf(UUID bill) { return jdbc.queryForObject("select status from whatsapp_bill_sends where bill_id=?", String.class, bill); }
  void due(UUID bill) { jdbc.update("update whatsapp_bill_sends set next_attempt_at=now() where bill_id=?", bill); }

  @Test void outletSwitchIsOffUntilAnOwnerTurnsItOn() throws Exception {
    var a = register(); var b = bill(a);
    post(a, "/api/v1/bills/" + b + "/whatsapp", in(true)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("WHATSAPP_AUTO_OFF"));
    var cashier = staff(a, "CASHIER");
    mvc.perform(MockMvcRequestBuilders.put("/api/v1/outlets/" + a.outlet() + "/whatsapp-auto").header("Authorization", "Bearer " + cashier.token()).contentType("application/json").content(json(Map.of("enabled", true)))).andExpect(status().isForbidden());
    autoOn(a);
    post(cashier, "/api/v1/bills/" + b + "/whatsapp", in(true)).andExpect(status().isCreated());
  }

  @Test void queuedSentThenDeliveredAndReadNeverBackwards() throws Exception {
    var a = register(); var b = bill(a); autoOn(a);
    post(a, "/api/v1/bills/" + b + "/whatsapp", in(true)).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("QUEUED")).andExpect(jsonPath("$.phoneMasked").exists());
    post(a, "/api/v1/bills/" + b + "/whatsapp", in(true)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_QUEUED"));
    due(b); assertEquals(1, svc.dispatchDue());
    assertEquals(1, calls.size());
    var c = calls.get(0);
    assertEquals("+919876543210", c.to()); assertEquals("bill_invoice", c.template()); assertEquals("en", c.lang()); assertEquals(6, c.params().size());
    assertEquals("Ravi", c.params().get(0)); assertTrue(c.params().get(4).contains("/b/")); assertTrue(c.params().get(2).contains("400"));
    assertEquals("SENT", statusOf(b));
    assertEquals("[]", jdbc.queryForObject("select params::text from whatsapp_bill_sends where bill_id=?", String.class, b), "the bill link is not kept after sending");
    var pid = jdbc.queryForObject("select provider_message_id from whatsapp_bill_sends where bill_id=?", String.class, b);
    hook(pid, "read").andExpect(status().isOk()); assertEquals("READ", statusOf(b));
    hook(pid, "delivered").andExpect(status().isOk()); assertEquals("READ", statusOf(b));
    hook("unknown-id", "delivered").andExpect(status().isOk());
    get(a, "/api/v1/bills/" + b + "/whatsapp").andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("READ"));
    due(b); assertEquals(0, svc.dispatchDue());
  }

  @Test void temporaryTroubleIsRetriedAndARefusalIsFinal() throws Exception {
    var a = register(); var b = bill(a); autoOn(a);
    post(a, "/api/v1/bills/" + b + "/whatsapp", in(true)).andExpect(status().isCreated());
    script.add(WhatsappSender.Result.retryLater("HTTP 503")); due(b);
    assertEquals(0, svc.dispatchDue()); assertEquals("QUEUED", statusOf(b));
    assertEquals(1, jdbc.queryForObject("select attempts from whatsapp_bill_sends where bill_id=?", Integer.class, b));
    assertEquals(0, svc.dispatchDue(), "not due again straight away");
    script.add(WhatsappSender.Result.refused("HTTP 400: template not approved")); due(b);
    assertEquals(0, svc.dispatchDue()); assertEquals("FAILED", statusOf(b));
    assertTrue(jdbc.queryForObject("select last_error from whatsapp_bill_sends where bill_id=?", String.class, b).contains("template"));
    post(a, "/api/v1/bills/" + b + "/whatsapp", in(true)).andExpect(status().isCreated());   // a failed one can be sent again
  }

  @Test void consentAndNumberAreCheckedAndATenantCannotSeeAnothersMessages() throws Exception {
    var a = register(); var b = bill(a); autoOn(a); var other = register();
    post(a, "/api/v1/bills/" + b + "/whatsapp", in(false)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("WHATSAPP_CONSENT_REQUIRED"));
    post(a, "/api/v1/bills/" + b + "/whatsapp", Map.of("consentConfirmed", true, "statementShown", SENTENCE)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PHONE_REQUIRED"));
    post(a, "/api/v1/bills/" + b + "/whatsapp", Map.of("phone", "123", "consentConfirmed", true, "statementShown", SENTENCE)).andExpect(status().isUnprocessableEntity());
    assertEquals(0, jdbc.queryForObject("select count(*) from whatsapp_bill_sends where bill_id=?", Integer.class, b));
    get(other, "/api/v1/bills/" + b + "/whatsapp").andExpect(status().isNotFound());
    post(other, "/api/v1/bills/" + b + "/whatsapp", in(true)).andExpect(status().is4xxClientError());
  }

  @Test void callbackNeedsTheRightCodeAndSignature() throws Exception {
    mvc.perform(MockMvcRequestBuilders.get("/api/v1/public/whatsapp/webhook?hub.mode=subscribe&hub.verify_token=vt&hub.challenge=abc123")).andExpect(status().isOk()).andExpect(content().string("abc123"));
    mvc.perform(MockMvcRequestBuilders.get("/api/v1/public/whatsapp/webhook?hub.mode=subscribe&hub.verify_token=nope&hub.challenge=abc123")).andExpect(status().isForbidden());
    mvc.perform(MockMvcRequestBuilders.post("/api/v1/public/whatsapp/webhook").contentType("application/json").content("{}").header("X-Hub-Signature-256", "sha256=" + "0".repeat(64))).andExpect(status().isForbidden());
  }
}
