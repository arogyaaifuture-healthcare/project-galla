package app.galla;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** Win-back: saved customers who have not been back for a while, with their last visit and spend. */
class LapsedCustomersApiTest extends TenantApiBase {
  ResultActions put(Acct a, String url, Object body) throws Exception { return mvc.perform(MockMvcRequestBuilders.put(url).header("Authorization", "Bearer " + a.token()).contentType(MediaType.APPLICATION_JSON).content(json(body))); }

  UUID visit(Acct a, UUID customer, int daysAgo) throws Exception {
    var o = id(post(a, "/api/v1/orders", Map.of("outletId", a.outlet(), "orderType", "TAKEAWAY")).andExpect(status().isCreated()));
    put(a, "/api/v1/orders/" + o + "/customer", Map.of("customerId", customer)).andExpect(status().isOk());
    jdbc.update("UPDATE orders SET status='PAID', business_date = current_date - ? WHERE id = ?", daysAgo, o);
    return o;
  }

  @Test void onlyCustomersWhoseLastVisitIsOldAreListed() throws Exception {
    var a = register();
    var old = id(post(a, "/api/v1/customers", Map.of("name", "Ravi", "phone", "9876500001")).andExpect(status().isCreated()));
    var recent = id(post(a, "/api/v1/customers", Map.of("name", "Meena", "phone", "9876500002")).andExpect(status().isCreated()));
    visit(a, old, 60); visit(a, recent, 60); visit(a, recent, 2);
    get(a, "/api/v1/customers/lapsed?days=30").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].name").value("Ravi")).andExpect(jsonPath("$[0].visits").value(1)).andExpect(jsonPath("$[0].phone").value("9876500001"));
    get(a, "/api/v1/customers/lapsed?days=90").andExpect(jsonPath("$.length()").value(0));
  }

  @Test void cashierCannotSeeItAndOtherRestaurantsAreSeparate() throws Exception {
    var a = register();
    get(staff(a, "CASHIER"), "/api/v1/customers/lapsed").andExpect(status().isForbidden());
    var c = id(post(a, "/api/v1/customers", Map.of("name", "Ravi", "phone", "9876500001")).andExpect(status().isCreated()));
    visit(a, c, 60);
    get(register(), "/api/v1/customers/lapsed").andExpect(jsonPath("$.length()").value(0));
  }
}
