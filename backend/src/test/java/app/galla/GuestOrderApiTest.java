package app.galla;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** H6: a guest scans the QR on a table, sees the menu and sends an order. Off by default. */
class GuestOrderApiTest extends TenantApiBase {
  record Fx(Acct a, UUID table, UUID item, String token) {}

  ResultActions put(Acct a, String url, Object body) throws Exception {
    return mvc.perform(MockMvcRequestBuilders.put(url).header("Authorization", "Bearer " + a.token()).contentType("application/json").content(json(body)));
  }
  ResultActions pubGet(String url) throws Exception { return mvc.perform(MockMvcRequestBuilders.get(url)); }
  ResultActions pubPost(String url, Object body) throws Exception { return mvc.perform(MockMvcRequestBuilders.post(url).contentType("application/json").content(json(body))); }
  Map<String, Object> order(UUID item, String qty) { return Map.of("guestName", "Asha", "lines", List.of(Map.of("menuItemId", item, "quantity", qty))); }

  Fx fixture(String mode) throws Exception {
    var a = register();
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Mains")).andExpect(status().isCreated()));
    var item = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Thali", "basePrice", "200.00")).andExpect(status().isCreated()));
    var area = id(post(a, "/api/v1/floor/areas", Map.of("outletId", a.outlet(), "name", "Hall")).andExpect(status().isCreated()));
    var table = id(post(a, "/api/v1/floor/tables", Map.of("outletId", a.outlet(), "areaId", area, "name", "T1")).andExpect(status().isCreated()));
    put(a, "/api/v1/outlets/" + a.outlet() + "/qr-ordering", Map.of("mode", mode)).andExpect(status().isOk());
    var token = body(post(a, "/api/v1/tables/" + table + "/qr", Map.of()).andExpect(status().isOk()).andReturn()).get("token").asText();
    return new Fx(a, table, item, token);
  }
  String url(Fx f) { return "/api/v1/public/table/" + f.token(); }

  @Test void offByDefaultAndBadCodesShowNothing() throws Exception {
    var f = fixture("OFF");
    pubGet(url(f)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QR_ORDERING_OFF"));
    pubPost(url(f) + "/orders", order(f.item(), "1")).andExpect(status().isConflict());
    pubGet("/api/v1/public/table/" + "x".repeat(24)).andExpect(status().isNotFound());
    pubGet("/api/v1/public/table/short").andExpect(status().isNotFound());
  }

  @Test void guestSeesMenuAndStaffAcceptsIntoTheKitchen() throws Exception {
    var f = fixture("APPROVE"); var a = f.a();
    pubGet(url(f)).andExpect(status().isOk()).andExpect(jsonPath("$.table").value("T1")).andExpect(jsonPath("$.items[0].name").value("Thali"));
    var g = body(pubPost(url(f) + "/orders", order(f.item(), "2")).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING")).andReturn());
    get(a, "/api/v1/guest-orders?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$[0].tableName").value("T1")).andExpect(jsonPath("$[0].lines[0].quantity").value("2"));
    post(a, "/api/v1/guest-orders/" + g.get("id").asText() + "/accept", Map.of()).andExpect(status().isOk());
    assertEquals(1, jdbc.queryForObject("select count(*) from kots where tenant_id=?", Integer.class, a.tenant()));
    pubGet(url(f) + "/orders/" + g.get("id").asText()).andExpect(jsonPath("$.status").value("ACCEPTED"));
    post(a, "/api/v1/guest-orders/" + g.get("id").asText() + "/accept", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_DECIDED"));
  }

  @Test void staffCanTurnAnOrderDownWithAReason() throws Exception {
    var f = fixture("APPROVE"); var a = f.a();
    var g = body(pubPost(url(f) + "/orders", order(f.item(), "1")).andExpect(status().isCreated()).andReturn());
    post(a, "/api/v1/guest-orders/" + g.get("id").asText() + "/reject", Map.of("reason", "Kitchen is closed")).andExpect(status().isOk());
    pubGet(url(f) + "/orders/" + g.get("id").asText()).andExpect(jsonPath("$.status").value("REJECTED"));
    post(a, "/api/v1/guest-orders/" + g.get("id").asText() + "/reject", Map.of("reason", "again please")).andExpect(status().isConflict());
  }

  @Test void autoModeGoesStraightToTheKitchen() throws Exception {
    var f = fixture("AUTO");
    pubPost(url(f) + "/orders", order(f.item(), "1")).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("AUTO_ACCEPTED"));
    assertEquals(1, jdbc.queryForObject("select count(*) from orders where table_id=? and status='OPEN'", Integer.class, f.table()));
  }

  @Test void badOrdersAreRefused() throws Exception {
    var f = fixture("APPROVE");
    pubPost(url(f) + "/orders", order(UUID.randomUUID(), "1")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("ITEM_UNAVAILABLE"));
    pubPost(url(f) + "/orders", order(f.item(), "0")).andExpect(status().isUnprocessableEntity());
    pubPost(url(f) + "/orders", order(f.item(), "100")).andExpect(status().isUnprocessableEntity());
    pubPost(url(f) + "/orders", Map.of("lines", List.of())).andExpect(status().isUnprocessableEntity());
    jdbc.update("update menu_items set available=false where id=?", f.item());
    pubPost(url(f) + "/orders", order(f.item(), "1")).andExpect(status().isUnprocessableEntity());
  }

  @Test void tooManyWaitingOrdersOnOneTableAreStopped() throws Exception {
    var f = fixture("APPROVE");
    for (int i = 0; i < 3; i++) pubPost(url(f) + "/orders", order(f.item(), "1")).andExpect(status().isCreated());
    pubPost(url(f) + "/orders", order(f.item(), "1")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TOO_MANY_PENDING"));
  }

  @Test void anotherRestaurantCannotSeeOrDecideThem() throws Exception {
    var f = fixture("APPROVE"); var other = register();
    var g = body(pubPost(url(f) + "/orders", order(f.item(), "1")).andExpect(status().isCreated()).andReturn());
    get(other, "/api/v1/guest-orders?outletId=" + f.a().outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    post(other, "/api/v1/guest-orders/" + g.get("id").asText() + "/accept", Map.of()).andExpect(status().isNotFound());
    post(other, "/api/v1/tables/" + f.table() + "/qr", Map.of()).andExpect(status().isNotFound());
  }

  @Test void cashierCannotChangeTheModeAndANewCodeKillsTheOldOne() throws Exception {
    var f = fixture("APPROVE"); var a = f.a(); var cashier = staff(a, "CASHIER");
    put(cashier, "/api/v1/outlets/" + a.outlet() + "/qr-ordering", Map.of("mode", "AUTO")).andExpect(status().isForbidden());
    put(a, "/api/v1/outlets/" + a.outlet() + "/qr-ordering", Map.of("mode", "BOGUS")).andExpect(status().isUnprocessableEntity());
    var fresh = body(post(a, "/api/v1/tables/" + f.table() + "/qr", Map.of()).andExpect(status().isOk()).andReturn()).get("token").asText();
    assertNotEquals(f.token(), fresh);
    pubGet(url(f)).andExpect(status().isNotFound());
    pubGet("/api/v1/public/table/" + fresh).andExpect(status().isOk());
  }

  @Test void inactiveSubscriptionSwitchesGuestOrderingOff() throws Exception {
    var f = fixture("APPROVE");
    jdbc.update("update subscriptions set trial_ends_at = now() - interval '10 days' where tenant_id=?", f.a().tenant());
    pubGet(url(f)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QR_ORDERING_OFF"));
  }
}
