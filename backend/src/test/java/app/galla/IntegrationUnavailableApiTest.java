package app.galla;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** With no integration key on the server, connecting is refused cleanly and nothing is stored; listing still works. */
class IntegrationUnavailableApiTest extends TenantApiBase {
  @Test void withoutAKeyConnectingIsUnavailableAndStoresNothing() throws Exception {
    var a = register();
    post(a, "/api/v1/integrations/accounts", Map.of("outletId", a.outlet(), "provider", "provx", "displayName", "X", "externalStoreId", "s1", "credentials", "c"))
        .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("INTEGRATIONS_UNAVAILABLE"));
    assertEquals(0, jdbc.queryForObject("select count(*) from integration_accounts where tenant_id=?", Integer.class, a.tenant()));
    get(a, "/api/v1/integrations/accounts").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
  }
}
