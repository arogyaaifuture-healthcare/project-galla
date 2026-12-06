package app.galla;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import app.galla.integration.FakePlatformAdapter;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** The public webhook: signature first, nothing stored for a bad caller, replays harmless (Phase 6 slice 4). */
@TestPropertySource(properties = {"galla.integration.key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=", "galla.integration.fake-platform=true"})
class WebhookApiTest extends TenantApiBase {
  private static final String SECRET = "whsec-test";

  private UUID account(Acct a, String provider, String secret) throws Exception {
    var in = new HashMap<String, Object>(Map.of("outletId", a.outlet(), "provider", provider, "displayName", "Test platform", "externalStoreId", "s-" + UUID.randomUUID(), "credentials", "creds"));
    if (secret != null) in.put("webhookSecret", secret);
    return id(post(a, "/api/v1/integrations/accounts", in).andExpect(status().isCreated()));
  }
  private ResultActions hook(String provider, UUID account, String body, String signature) throws Exception {
    var req = MockMvcRequestBuilders.post("/api/v1/webhooks/orders/" + provider + "/" + account).contentType(MediaType.APPLICATION_JSON).content(body);
    if (signature != null) req = req.header(FakePlatformAdapter.SIGNATURE_HEADER, signature);
    return mvc.perform(req);
  }
  private ResultActions signed(UUID account, String body) throws Exception { return hook("provx", account, body, FakePlatformAdapter.sign(body, SECRET)); }
  private static String created(String id) {
    return "{\"type\":\"order.created\",\"order\":{\"id\":\"" + id + "\",\"placedAt\":\"2026-12-06T09:00:00Z\",\"paymentMode\":\"PREPAID\",\"total\":\"241.00\",\"note\":\"less spicy\",\"items\":[{\"id\":\"p1\",\"name\":\"Butter Naan\",\"qty\":2,\"price\":\"120.50\"}]}}";
  }
  private int orders(UUID acc) { return jdbc.queryForObject("select count(*) from external_orders where integration_account_id=?", Integer.class, acc); }

  @Test void aSignedOrderIsStoredAndAReplayChangesNothing() throws Exception {
    var a = register(); var acc = account(a, "provx", SECRET);
    signed(acc, created("X-1")).andExpect(status().isOk()).andExpect(jsonPath("$.result").value("RECEIVED"));
    signed(acc, created("X-1")).andExpect(status().isOk()).andExpect(jsonPath("$.result").value("DUPLICATE"));
    assertEquals(1, orders(acc));
    var row = jdbc.queryForMap("select status, provider_order_total, payment_mode from external_orders where integration_account_id=?", acc);
    assertEquals("NEEDS_MAPPING", row.get("status")); assertEquals("PREPAID", row.get("payment_mode"));
    assertEquals("CONNECTED", jdbc.queryForObject("select status from integration_accounts where id=?", String.class, acc));
    assertNotNull(jdbc.queryForObject("select last_sync_at from integration_accounts where id=?", java.sql.Timestamp.class, acc));
    assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='ONLINE_ORDER_RECEIVED'", Integer.class, a.tenant()), "only the first delivery is audited");
    get(a, "/api/v1/integrations/orders").andExpect(jsonPath("$[0].externalOrderId").value("X-1"));
  }

  @Test void aWrongOrMissingSignatureStoresNothing() throws Exception {
    var a = register(); var acc = account(a, "provx", SECRET);
    hook("provx", acc, created("X-1"), FakePlatformAdapter.sign(created("X-1"), "another-secret")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("WEBHOOK_SIGNATURE_INVALID"));
    hook("provx", acc, created("X-1"), null).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("WEBHOOK_SIGNATURE_INVALID"));
    hook("provx", acc, created("X-1"), FakePlatformAdapter.sign(created("X-2"), SECRET)).andExpect(status().isUnauthorized());
    assertEquals(0, orders(acc));
    assertNull(jdbc.queryForObject("select last_sync_at from integration_accounts where id=?", java.sql.Timestamp.class, acc), "a rejected call leaves no trace on the account");
    var noSecret = account(a, "provx", null);
    hook("provx", noSecret, created("X-1"), FakePlatformAdapter.sign(created("X-1"), SECRET)).andExpect(status().isUnauthorized());
    assertEquals(0, orders(noSecret), "with no secret on file nothing can be verified, so nothing is accepted");
  }

  @Test void aSecretOnlyWorksForItsOwnAccount() throws Exception {
    var a = register(); var one = account(a, "provx", SECRET); var two = account(a, "provx", "different-secret");
    signed(one, created("X-1")).andExpect(status().isOk());
    signed(two, created("X-1")).andExpect(status().isUnauthorized());
    var b = register(); var theirs = account(b, "provx", "other");
    signed(theirs, created("X-1")).andExpect(status().isUnauthorized());
  }

  @Test void unknownSwitchedOffOrMismatchedAddressesAreNotFound() throws Exception {
    var a = register(); var acc = account(a, "provx", SECRET);
    signed(UUID.randomUUID(), created("X-1")).andExpect(status().isNotFound());
    hook("zomato", acc, created("X-1"), FakePlatformAdapter.sign(created("X-1"), SECRET)).andExpect(status().isNotFound());
    var noAdapter = account(a, "swiggy", SECRET);
    hook("swiggy", noAdapter, created("X-1"), FakePlatformAdapter.sign(created("X-1"), SECRET)).andExpect(status().isNotFound());
    patch(a, "/api/v1/integrations/accounts/" + acc, Map.of("enabled", false)).andExpect(status().isOk());
    signed(acc, created("X-1")).andExpect(status().isNotFound());
    assertEquals(0, orders(acc));
  }

  @Test void aSignedButUnreadableOrOversizedBodyIsRefused() throws Exception {
    var a = register(); var acc = account(a, "provx", SECRET);
    signed(acc, "not json").andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("WEBHOOK_PAYLOAD_INVALID"));
    signed(acc, "{\"type\":\"order.exploded\"}").andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("WEBHOOK_PAYLOAD_INVALID"));
    signed(acc, "{\"type\":\"order.created\",\"order\":{\"id\":\"X-9\",\"items\":[{\"id\":\"p1\",\"name\":\"N\",\"qty\":0,\"price\":\"1\"}]}}").andExpect(status().isUnprocessableEntity());
    var big = created("X-1") + " ".repeat(256 * 1024);
    signed(acc, big).andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.code").value("PAYLOAD_TOO_LARGE"));
    assertEquals(0, orders(acc));
  }

  @Test void statusEventsAreAppliedOnceAndUnknownOrdersAreSaid() throws Exception {
    var a = register(); var acc = account(a, "provx", SECRET);
    signed(acc, created("X-1")).andExpect(status().isOk());
    var cancel = "{\"type\":\"order.cancelled\",\"eventId\":\"ev-1\",\"orderId\":\"X-1\",\"reason\":\"Customer changed mind\"}";
    signed(acc, cancel).andExpect(status().isOk()).andExpect(jsonPath("$.result").value("APPLIED"));
    signed(acc, cancel).andExpect(status().isOk()).andExpect(jsonPath("$.result").value("DUPLICATE_EVENT"));
    assertEquals("CANCELLED", jdbc.queryForObject("select status from external_orders where integration_account_id=?", String.class, acc));
    signed(acc, "{\"type\":\"order.ready\",\"eventId\":\"ev-2\",\"orderId\":\"NOPE\"}").andExpect(status().isOk()).andExpect(jsonPath("$.result").value("UNKNOWN_ORDER"));
  }
}
