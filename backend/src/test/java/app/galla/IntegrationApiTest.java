package app.galla;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** Online-order integration accounts (plan 27.A, Phase 6 slice 1). */
@TestPropertySource(properties = "galla.integration.key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=")
class IntegrationApiTest extends TenantApiBase {
  private Map<String, Object> in(Acct a, String store) {
    return new HashMap<>(Map.of("outletId", a.outlet(), "provider", "provx", "displayName", "Test platform", "externalStoreId", store, "credentials", "super-secret-token", "webhookSecret", "hook-secret"));
  }
  private String store() { return "store-" + UUID.randomUUID(); }

  @Test void ownerConnectsAnAccountAndSecretsNeverComeBack() throws Exception {
    var a = register(); var s = store();
    var res = post(a, "/api/v1/integrations/accounts", in(a, s)).andExpect(status().isCreated())
        .andExpect(jsonPath("$.provider").value("provx")).andExpect(jsonPath("$.kind").value("AGGREGATOR")).andExpect(jsonPath("$.status").value("PENDING"))
        .andExpect(jsonPath("$.autoAccept").value(false)).andExpect(jsonPath("$.acceptSlaSeconds").value(180)).andExpect(jsonPath("$.storeOpen").value(true))
        .andExpect(jsonPath("$.credentials").doesNotExist()).andExpect(jsonPath("$.credentialsEncrypted").doesNotExist()).andReturn();
    assertFalse(res.getResponse().getContentAsString().contains("super-secret-token"));
    var id = UUID.fromString(body(res).get("id").asText());
    var stored = jdbc.queryForObject("select credentials_encrypted from integration_accounts where id=?", String.class, id);
    assertFalse(stored.contains("super-secret-token"), "credentials are encrypted at rest");
    var audit = jdbc.queryForObject("select coalesce(after_data::text,'') || coalesce(before_data::text,'') from audit_logs where tenant_id=? and action='INTEGRATION_ACCOUNT_CREATED'", String.class, a.tenant());
    assertFalse(audit.contains("super-secret-token") || audit.contains("hook-secret"), "no secret in the audit trail");
    var list = get(a, "/api/v1/integrations/accounts?outletId=" + a.outlet()).andExpect(status().isOk()).andReturn();
    assertEquals(1, body(list).size()); assertFalse(list.getResponse().getContentAsString().contains("super-secret-token"));
  }

  @Test void onlyTheOwnerChangesAndManagersMayLookAndOthersCannot() throws Exception {
    var a = register(); var manager = staff(a, "MANAGER"); var cashier = staff(a, "CASHIER");
    post(manager, "/api/v1/integrations/accounts", in(a, store())).andExpect(status().isForbidden());
    var id = id(post(a, "/api/v1/integrations/accounts", in(a, store())).andExpect(status().isCreated()));
    get(manager, "/api/v1/integrations/accounts").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
    get(cashier, "/api/v1/integrations/accounts").andExpect(status().isForbidden());
    patch(manager, "/api/v1/integrations/accounts/" + id, Map.of("autoAccept", true)).andExpect(status().isForbidden());
  }

  @Test void checksInputAndKeepsRestaurantsApart() throws Exception {
    var a = register(); var other = register();
    var bad = in(a, store()); bad.put("provider", "Provx"); post(a, "/api/v1/integrations/accounts", bad).andExpect(status().isUnprocessableEntity());
    bad = in(a, store()); bad.put("kind", "OTHER"); post(a, "/api/v1/integrations/accounts", bad).andExpect(status().isUnprocessableEntity());
    bad = in(a, store()); bad.put("credentials", " "); post(a, "/api/v1/integrations/accounts", bad).andExpect(status().isUnprocessableEntity());
    bad = in(a, store()); bad.put("outletId", other.outlet()); post(a, "/api/v1/integrations/accounts", bad).andExpect(status().isNotFound());
    get(a, "/api/v1/integrations/accounts?outletId=" + other.outlet()).andExpect(status().isNotFound());
    var id = id(post(a, "/api/v1/integrations/accounts", in(a, store())).andExpect(status().isCreated()));
    get(other, "/api/v1/integrations/accounts").andExpect(jsonPath("$.length()").value(0));
    patch(other, "/api/v1/integrations/accounts/" + id, Map.of("autoAccept", true)).andExpect(status().isNotFound());
    patch(a, "/api/v1/integrations/accounts/" + id, Map.of("acceptSlaSeconds", 10)).andExpect(status().isUnprocessableEntity());
    patch(a, "/api/v1/integrations/accounts/" + UUID.randomUUID(), Map.of("autoAccept", true)).andExpect(status().isNotFound());
  }

  @Test void aStoreCanOnlyBeConnectedOnce() throws Exception {
    var a = register(); var other = register(); var s = store();
    var id = id(post(a, "/api/v1/integrations/accounts", in(a, s)).andExpect(status().isCreated()));
    post(a, "/api/v1/integrations/accounts", in(a, s)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INTEGRATION_STORE_IN_USE"));
    var o = in(other, s); post(other, "/api/v1/integrations/accounts", o).andExpect(status().isConflict());
    // disabling frees the store; turning it back on while someone else holds it is refused
    patch(a, "/api/v1/integrations/accounts/" + id, Map.of("enabled", false)).andExpect(jsonPath("$.status").value("DISABLED"));
    post(other, "/api/v1/integrations/accounts", o).andExpect(status().isCreated());
    patch(a, "/api/v1/integrations/accounts/" + id, Map.of("enabled", true)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INTEGRATION_STORE_IN_USE"));
  }

  @Test void settingsChangeAndNewCredentialsNeedAFreshConnectionTest() throws Exception {
    var a = register(); var id = id(post(a, "/api/v1/integrations/accounts", in(a, store())).andExpect(status().isCreated()));
    var before = jdbc.queryForObject("select credentials_encrypted from integration_accounts where id=?", String.class, id);
    jdbc.update("update integration_accounts set status='CONNECTED', last_error='old problem' where id=?", id);
    patch(a, "/api/v1/integrations/accounts/" + id, Map.of("autoAccept", true, "acceptSlaSeconds", 240, "storeOpen", false, "displayName", "  Renamed  "))
        .andExpect(status().isOk()).andExpect(jsonPath("$.autoAccept").value(true)).andExpect(jsonPath("$.acceptSlaSeconds").value(240)).andExpect(jsonPath("$.storeOpen").value(false))
        .andExpect(jsonPath("$.displayName").value("Renamed")).andExpect(jsonPath("$.status").value("CONNECTED")).andExpect(jsonPath("$.lastError").value("old problem")).andExpect(jsonPath("$.version").value(1));
    assertEquals(before, jdbc.queryForObject("select credentials_encrypted from integration_accounts where id=?", String.class, id), "credentials untouched when not sent");
    patch(a, "/api/v1/integrations/accounts/" + id, Map.of("credentials", "new-secret")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING")).andExpect(jsonPath("$.lastError").doesNotExist());
    assertNotEquals(before, jdbc.queryForObject("select credentials_encrypted from integration_accounts where id=?", String.class, id));
    assertEquals(2, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='INTEGRATION_ACCOUNT_UPDATED'", Integer.class, a.tenant()));
    var audit = jdbc.queryForObject("select string_agg(coalesce(after_data::text,'') || coalesce(before_data::text,''), ' ') from audit_logs where tenant_id=? and action='INTEGRATION_ACCOUNT_UPDATED'", String.class, a.tenant());
    assertTrue(audit.contains("credentials")); assertFalse(audit.contains("new-secret"));
  }
}
