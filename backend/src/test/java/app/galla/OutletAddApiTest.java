package app.galla;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** An owner adds another outlet; the plan decides how many. */
class OutletAddApiTest extends TenantApiBase {
  private void biggerPlan(Acct a, int outlets) {
    var plan = jdbc.sql("INSERT INTO plans(code,name,currency_code,price_monthly,price_yearly,trial_days,max_outlets,max_users,sort_order) VALUES (:c,'Chain','INR',0,0,30,:n,10,9) RETURNING id")
        .param("c", "CHAIN-" + UUID.randomUUID().toString().substring(0, 8)).param("n", outlets).query(UUID.class).single();
    jdbc.sql("UPDATE subscriptions SET plan_id=:p WHERE tenant_id=:t").param("p", plan).param("t", a.tenant()).update();
  }

  @Test void thePlanLimitStopsAnExtraOutlet() throws Exception {
    var a = register();
    post(a, "/api/v1/outlets", Map.of("name", "Second")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAN_LIMIT_OUTLETS"));
  }

  @Test void ownerAddsOutletAndItListsAndCopiesRegion() throws Exception {
    var a = register(); biggerPlan(a, 3);
    var created = body(post(a, "/api/v1/outlets", Map.of("name", "  Indiranagar  ", "city", "Bengaluru")).andExpect(status().isCreated()).andReturn());
    assertEquals("Indiranagar", created.path("name").asText());
    assertEquals("Bengaluru", created.path("city").asText());
    assertNotEquals(a.outlet().toString(), created.path("id").asText());
    var list = body(get(a, "/api/v1/outlets").andExpect(status().isOk()).andReturn());
    assertEquals(2, list.size());
    var row = jdbc.sql("SELECT country_code, currency_code, timezone FROM outlets WHERE id=:i").param("i", UUID.fromString(created.path("id").asText())).query().singleRow();
    assertEquals("IN", String.valueOf(row.get("country_code")).trim()); assertEquals("INR", String.valueOf(row.get("currency_code")).trim()); assertEquals("Asia/Kolkata", row.get("timezone"));
    post(a, "/api/v1/outlets", Map.of("name", "Third")).andExpect(status().isCreated());
    post(a, "/api/v1/outlets", Map.of("name", "Fourth")).andExpect(status().isConflict());
  }

  @Test void onlyTheOwnerAddsAndTheNameIsRequired() throws Exception {
    var a = register(); biggerPlan(a, 3);
    var mgr = staff(a, "MANAGER");
    post(mgr, "/api/v1/outlets", Map.of("name", "Nope")).andExpect(status().isForbidden());
    post(a, "/api/v1/outlets", Map.of("name", " ")).andExpect(status().isUnprocessableEntity());
  }
}
