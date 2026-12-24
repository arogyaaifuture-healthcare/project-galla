package app.galla;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The owner sees every outlet side by side; nobody else does, and one restaurant never sees another's. */
class ChainOverviewApiTest extends TenantApiBase {
  private void biggerPlan(Acct a) {
    var plan = UUID.randomUUID();
    jdbc.update("INSERT INTO plans(id,code,name,currency_code,price_monthly,price_yearly,trial_days,max_outlets,max_users,sort_order) VALUES (?,?,'Chain','INR',0,0,30,3,10,9)", plan, "CHAIN-" + plan.toString().substring(0, 8));
    jdbc.update("UPDATE subscriptions SET plan_id=? WHERE tenant_id=?", plan, a.tenant());
  }
  private void sell(Acct a, String price) throws Exception {
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Mains")).andExpect(status().isCreated()));
    var item = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Thali", "basePrice", price)).andExpect(status().isCreated()));
    jdbc.update("update outlets set prices_include_tax=false, round_off_mode='NONE', service_charge_percent=0 where id=?", a.outlet());
    var o = id(post(a, "/api/v1/orders", Map.of("outletId", a.outlet(), "orderType", "TAKEAWAY")).andExpect(status().isCreated()));
    post(a, "/api/v1/orders/" + o + "/items", Map.of("menuItemId", item, "quantity", "1")).andExpect(status().isCreated());
    var b = body(post(a, "/api/v1/orders/" + o + "/bills", Map.of()).andExpect(status().isCreated()).andReturn());
    post(a, "/api/v1/bills/" + b.get("id").asText() + "/payments", Map.of("method", "CASH", "amount", b.get("grandTotal").asText())).andExpect(status().isCreated());
  }

  @Test void ownerSeesEachOutletAndTheTotal() throws Exception {
    var a = register(); biggerPlan(a);
    var second = body(post(a, "/api/v1/outlets", Map.of("name", "Indiranagar")).andExpect(status().isCreated()).andReturn());
    sell(a, "200.00");
    var o = body(get(a, "/api/v1/reports/outlets-overview").andExpect(status().isOk()).andReturn());
    assertEquals(2, o.get("outlets").asInt());
    assertEquals(2, o.get("byOutlet").size());
    assertEquals(1, o.get("bills").asInt()); assertEquals(1, o.get("orders").asInt());
    assertEquals("200.00", o.get("sales").asText()); assertEquals("200.00", o.get("collected").asText());
    var rows = o.get("byOutlet");
    var mine = a.outlet().toString().equals(rows.get(0).get("outletId").asText()) ? rows.get(0) : rows.get(1);
    var other = mine == rows.get(0) ? rows.get(1) : rows.get(0);
    assertEquals("200.00", mine.get("sales").asText()); assertEquals("0.00", other.get("sales").asText());
    assertEquals(second.get("id").asText(), other.get("outletId").asText());
  }

  @Test void onlyTheOwnerAndOnlyTheirOwnRestaurant() throws Exception {
    var a = register();
    get(staff(a, "MANAGER"), "/api/v1/reports/outlets-overview").andExpect(status().isForbidden());
    get(staff(a, "CASHIER"), "/api/v1/reports/outlets-overview").andExpect(status().isForbidden());
    var b = register();
    var o = body(get(b, "/api/v1/reports/outlets-overview").andExpect(status().isOk()).andReturn());
    assertEquals(1, o.get("byOutlet").size()); assertEquals(b.outlet().toString(), o.get("byOutlet").get(0).get("outletId").asText());
  }

  @Test void datesAreChecked() throws Exception {
    var a = register();
    get(a, "/api/v1/reports/outlets-overview?from=nope").andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("BAD_DATE"));
    get(a, "/api/v1/reports/outlets-overview?from=2026-02-01&to=2026-01-01").andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("BAD_RANGE"));
    get(a, "/api/v1/reports/outlets-overview?from=2020-01-01&to=2026-01-01").andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("RANGE_TOO_LONG"));
    assertTrue(body(get(a, "/api/v1/reports/outlets-overview?from=2026-01-01&to=2026-01-31").andReturn()).get("byOutlet").size() >= 1);
  }
}
