package app.galla;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** S4: the restaurant's own ordering link. Public page and orders, staff accept and reject, owner settings, and the guards between them. */
class OwnSiteApiTest extends TenantApiBase {
  static final AtomicInteger ips = new AtomicInteger(1);
  /** Each caller gets its own address so the per-address limits of one test never touch another. */
  static String ip() { return "10.9." + (ips.incrementAndGet() / 250) + "." + (ips.get() % 250); }
  ResultActions put(Acct a, String url, Object body) throws Exception { return mvc.perform(MockMvcRequestBuilders.put(url).header("Authorization", "Bearer " + a.token()).contentType(MediaType.APPLICATION_JSON).content(json(body))); }
  ResultActions pub(String url) throws Exception { return mvc.perform(MockMvcRequestBuilders.get(url).header("CF-Connecting-IP", ip())); }
  ResultActions pubPost(String url, Object body, String ip) throws Exception { return mvc.perform(MockMvcRequestBuilders.post(url).header("CF-Connecting-IP", ip).contentType(MediaType.APPLICATION_JSON).content(json(body))); }
  ResultActions pubPost(String url, Object body) throws Exception { return pubPost(url, body, ip()); }

  record Shop(Acct a, String slug, UUID item) {}
  static Map<String, Object> settings(Object... kv) {
    var m = new java.util.LinkedHashMap<String, Object>(Map.of("enabled", true, "acceptsTakeaway", true, "acceptsDelivery", true, "minOrder", "0", "prepMinutes", 25, "paused", false));
    for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
    return m;
  }
  /** An outlet with one 150 rupee item and the link switched on for pickup and delivery. */
  Shop shop(Object... kv) throws Exception {
    var a = register();
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Mains")).andExpect(status().isCreated()));
    var item = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Thali", "basePrice", "150.00")).andExpect(status().isCreated()));
    var s = body(put(a, "/api/v1/outlets/" + a.outlet() + "/ordering-page", settings(kv)).andExpect(status().isOk()).andReturn());
    return new Shop(a, s.path("slug").asText(), item);
  }
  Map<String, Object> order(Shop s, Object... kv) {
    var m = new java.util.LinkedHashMap<String, Object>(Map.of("type", "TAKEAWAY", "name", "Ravi", "phone", "98765 43210", "lines", List.of(Map.of("menuItemId", s.item(), "quantity", "2"))));
    for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
    return m;
  }
  String send(Shop s, Object... kv) throws Exception { return id(pubPost("/api/v1/public/order/" + s.slug() + "/orders", order(s, kv)).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"))).toString(); }
  int count(String sql, Object... args) { return jdbc.queryForObject(sql, Integer.class, args); }

  @Test void theOwnerSwitchesTheLinkOnAndGetsAReadableName() throws Exception {
    var a = register();
    get(a, "/api/v1/outlets/" + a.outlet() + "/ordering-page").andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false)).andExpect(jsonPath("$.slug").value("")).andExpect(jsonPath("$.acceptsTakeaway").value(true));
    var s = body(put(a, "/api/v1/outlets/" + a.outlet() + "/ordering-page", settings("openFrom", "10:00", "openTo", "22:30", "message", " Fresh daily ", "minOrder", "99.5")).andExpect(status().isOk()).andExpect(jsonPath("$.minOrder").value("99.50")).andExpect(jsonPath("$.message").value("Fresh daily")).andExpect(jsonPath("$.openFrom").value("10:00")).andReturn());
    assertTrue(s.path("slug").asText().matches("^[a-z0-9][a-z0-9-]{1,38}[a-z0-9]$"), "a usable name was made from the restaurant's name: " + s.path("slug").asText());
    put(a, "/api/v1/outlets/" + a.outlet() + "/ordering-page", settings()).andExpect(jsonPath("$.slug").value(s.path("slug").asText()));      // saving again keeps the name
    assertEquals(2, count("select count(*) from audit_logs where tenant_id=? and action='OWN_ORDERING_PAGE_CHANGED'", a.tenant()));
  }

  @Test void settingsAreValidatedAndProtected() throws Exception {
    var s = shop(); var url = "/api/v1/outlets/" + s.a().outlet() + "/ordering-page"; var other = register();
    put(s.a(), url, settings("slug", "admin")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("SLUG_RESERVED"));
    put(s.a(), url, settings("slug", "Bad Name!")).andExpect(status().isUnprocessableEntity());
    put(s.a(), url, settings("openFrom", "10:00")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("HOURS_INCOMPLETE"));
    put(s.a(), url, settings("openFrom", "10:00", "openTo", "10:00")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("HOURS_INVALID"));
    put(s.a(), url, settings("acceptsTakeaway", false, "acceptsDelivery", false)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("NO_TYPE"));
    put(s.a(), url, settings("prepMinutes", 3)).andExpect(status().isUnprocessableEntity());
    put(s.a(), url, settings("minOrder", "-5")).andExpect(status().isUnprocessableEntity());
    put(other, "/api/v1/outlets/" + other.outlet() + "/ordering-page", settings("slug", s.slug())).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SLUG_TAKEN"));
    put(other, url, settings()).andExpect(status().isNotFound());
    get(other, url).andExpect(status().isNotFound());
    var cashier = staff(s.a(), "CASHIER");
    get(cashier, url).andExpect(status().isForbidden()); put(cashier, url, settings()).andExpect(status().isForbidden());
  }

  @Test void thePublicPageShowsOnlyWhatACustomerNeedsAndIsHiddenWhenOff() throws Exception {
    var s = shop();
    var out = pub("/api/v1/public/order/" + s.slug()).andExpect(status().isOk()).andExpect(jsonPath("$.open").value(true)).andExpect(jsonPath("$.items[0].name").value("Thali")).andExpect(jsonPath("$.delivery").value(true))
        .andExpect(jsonPath("$.prepMinutes").value(25)).andReturn().getResponse().getContentAsString();
    assertFalse(out.contains(s.a().tenant().toString()) || out.contains(s.a().outlet().toString()), "no internal ids on a public page");
    pub("/api/v1/public/order/does-not-exist").andExpect(status().isNotFound());
    put(s.a(), "/api/v1/outlets/" + s.a().outlet() + "/ordering-page", settings("enabled", false)).andExpect(status().isOk());
    pub("/api/v1/public/order/" + s.slug()).andExpect(status().isNotFound());
    pubPost("/api/v1/public/order/" + s.slug() + "/orders", order(s)).andExpect(status().isNotFound());
  }

  @Test void aDishPictureShowsOnTheOwnPageAndIsServedWithoutSigningIn() throws Exception {
    var s = shop();
    var item = jdbc.queryForObject("select id from menu_items where outlet_id=? limit 1", java.util.UUID.class, s.a().outlet());
    pub("/api/v1/public/order/" + s.slug()).andExpect(jsonPath("$.items[0].photo").doesNotExist());
    var jpeg = new byte[300]; jpeg[0] = (byte) 0xFF; jpeg[1] = (byte) 0xD8; jpeg[2] = (byte) 0xFF;
    mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/v1/menu/items/" + item + "/photo").header("Authorization", "Bearer " + s.a().token()).contentType("image/jpeg").content(jpeg)).andExpect(status().isOk());
    pub("/api/v1/public/order/" + s.slug()).andExpect(jsonPath("$.items[0].photo").value(org.hamcrest.Matchers.startsWith("/api/v1/public/menu-photos/" + item + "?v=")));
    mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/public/menu-photos/" + item)).andExpect(status().isOk()).andExpect(header().string("Content-Type", "image/jpeg")).andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("max-age=86400")));
  }

  @Test void aPickupOrderIsAcceptedIntoTheKitchenAndMarkedAsOwnLink() throws Exception {
    var s = shop(); var cashier = staff(s.a(), "CASHIER");
    var id = send(s, "note", "less spicy");
    pub("/api/v1/public/order/" + s.slug() + "/orders/" + id).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));
    var list = get(cashier, "/api/v1/own-orders?outletId=" + s.a().outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].name").value("Ravi")).andExpect(jsonPath("$[0].phone").value("9876543210"))
        .andExpect(jsonPath("$[0].estimate").value("300.00")).andExpect(jsonPath("$[0].lines[0].name").value("Thali")).andExpect(jsonPath("$[0].lines[0].quantity").value("2"));
    post(cashier, "/api/v1/own-orders/" + id + "/accept", Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACCEPTED"));
    var order = jdbc.queryForMap("select o.id, o.order_type, o.order_source, o.notes from own_site_orders w join orders o on o.id = w.order_id where w.id = ?::uuid", id);
    assertEquals("TAKEAWAY", order.get("order_type")); assertEquals("OWN_SITE", order.get("order_source")); assertTrue(order.get("notes").toString().contains("Ravi") && order.get("notes").toString().contains("9876543210"));
    assertEquals(1, count("select count(*) from order_items where order_id=?::uuid and quantity=2 and kot_id is not null", order.get("id").toString()), "the lines went to the kitchen");
    pub("/api/v1/public/order/" + s.slug() + "/orders/" + id).andExpect(jsonPath("$.status").value("ACCEPTED")).andExpect(jsonPath("$.message").value("Accepted. It should be ready in about 25 minutes.")).andExpect(jsonPath("$.stage").value("ACCEPTED"));
    jdbc.update("update order_items set kitchen_status='PREPARING' where order_id=?::uuid", order.get("id").toString());
    pub("/api/v1/public/order/" + s.slug() + "/orders/" + id).andExpect(jsonPath("$.stage").value("PREPARING")).andExpect(jsonPath("$.message").value("The kitchen is making your order."));
    get(cashier, "/api/v1/own-orders?outletId=" + s.a().outlet()).andExpect(jsonPath("$.length()").value(0));
    post(cashier, "/api/v1/own-orders/" + id + "/accept", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_DECIDED"));
    assertEquals(1, count("select count(*) from audit_logs where tenant_id=? and action='OWN_SITE_ORDER_ACCEPTED'", s.a().tenant()));
    assertNotNull(list);
  }

  @Test void aDeliveryOrderCarriesItsAddressIntoTheDeliveryScreen() throws Exception {
    var s = shop();
    pubPost("/api/v1/public/order/" + s.slug() + "/orders", order(s, "type", "DELIVERY")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("ADDRESS_REQUIRED"));
    var id = send(s, "type", "DELIVERY", "address", "12 MG Road, Indiranagar, Bengaluru");
    post(s.a(), "/api/v1/own-orders/" + id + "/accept", Map.of()).andExpect(status().isOk());
    var d = jdbc.queryForMap("select d.customer_name, d.customer_phone, d.address_text, o.order_type from own_site_orders w join deliveries d on d.order_id = w.order_id join orders o on o.id = d.order_id where w.id = ?::uuid", id);
    assertEquals("DELIVERY", d.get("order_type")); assertEquals("12 MG Road, Indiranagar, Bengaluru", d.get("address_text")); assertEquals("9876543210", d.get("customer_phone")); assertEquals("Ravi", d.get("customer_name"));
  }

  @Test void aTurnedDownOrderTellsTheCustomerAndNeverReachesTheKitchen() throws Exception {
    var s = shop(); var id = send(s);
    post(s.a(), "/api/v1/own-orders/" + id + "/reject", Map.of("reason", "ab")).andExpect(status().isUnprocessableEntity());
    post(s.a(), "/api/v1/own-orders/" + id + "/reject", Map.of("reason", "Out of stock")).andExpect(status().isOk());
    pub("/api/v1/public/order/" + s.slug() + "/orders/" + id).andExpect(jsonPath("$.status").value("REJECTED")).andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("stock"))));
    assertEquals(0, count("select count(*) from orders where tenant_id=?", s.a().tenant()));
    post(s.a(), "/api/v1/own-orders/" + id + "/accept", Map.of()).andExpect(status().isConflict());
    assertEquals("Out of stock", jdbc.queryForObject("select reject_reason from own_site_orders where id=?::uuid", String.class, id));
  }

  @Test void badOrdersAreRefusedWithAMessageTheCustomerCanRead() throws Exception {
    var s = shop("minOrder", "400", "acceptsDelivery", false); var url = "/api/v1/public/order/" + s.slug() + "/orders";
    pubPost(url, order(s)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("MIN_ORDER")).andExpect(jsonPath("$.detail").value("The minimum order is ₹400.00. Please add something more."));
    pubPost(url, order(s, "lines", List.of(Map.of("menuItemId", s.item(), "quantity", "3")), "phone", "12345")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("BAD_PHONE"));
    pubPost(url, order(s, "lines", List.of(Map.of("menuItemId", s.item(), "quantity", "3")), "type", "DELIVERY", "address", "12 MG Road, Indiranagar")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TYPE_NOT_OFFERED"));
    pubPost(url, order(s, "lines", List.of(Map.of("menuItemId", UUID.randomUUID(), "quantity", "3")))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("ITEM_UNAVAILABLE"));
    pubPost(url, order(s, "lines", List.of())).andExpect(status().isUnprocessableEntity());
    pubPost(url, order(s, "name", "  ")).andExpect(status().isUnprocessableEntity());
    pubPost(url, order(s, "lines", List.of(Map.of("menuItemId", s.item(), "quantity", "100")))).andExpect(status().isUnprocessableEntity());
    assertEquals(0, count("select count(*) from own_site_orders where tenant_id=?", s.a().tenant()));
    send(s, "lines", List.of(Map.of("menuItemId", s.item(), "quantity", "3")), "phone", "+91 98765 43210");
    assertEquals("9876543210", jdbc.queryForObject("select customer_phone from own_site_orders where tenant_id=?", String.class, s.a().tenant()), "the number is stored in one clean form");
  }

  @Test void pausedOrOutsideTheHoursTheLinkTakesNoOrders() throws Exception {
    var s = shop("paused", true); var url = "/api/v1/public/order/" + s.slug();
    pub(url).andExpect(status().isOk()).andExpect(jsonPath("$.open").value(false)).andExpect(jsonPath("$.closedReason").isNotEmpty()).andExpect(jsonPath("$.items.length()").value(1));
    pubPost(url + "/orders", order(s)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CLOSED"));
    var zone = ZoneId.of(jdbc.queryForObject("select timezone from outlets where id=?", String.class, s.a().outlet())); var now = LocalTime.now(zone);
    var from = now.plusHours(2).withSecond(0).withNano(0); var to = now.plusHours(3).withSecond(0).withNano(0);
    put(s.a(), "/api/v1/outlets/" + s.a().outlet() + "/ordering-page", settings("openFrom", from.toString(), "openTo", to.toString())).andExpect(status().isOk());
    pubPost(url + "/orders", order(s)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CLOSED"));
    put(s.a(), "/api/v1/outlets/" + s.a().outlet() + "/ordering-page", settings("openFrom", now.minusHours(1).withSecond(0).withNano(0).toString(), "openTo", now.plusHours(1).withSecond(0).withNano(0).toString())).andExpect(status().isOk());
    pub(url).andExpect(jsonPath("$.open").value(true));
  }

  @Test void theSameTapSentTwiceIsOneOrderAndABotFieldStoresNothing() throws Exception {
    var s = shop(); var url = "/api/v1/public/order/" + s.slug() + "/orders";
    var a = id(pubPost(url, order(s, "key", "k-1")).andExpect(status().isCreated())); var b = id(pubPost(url, order(s, "key", "k-1")).andExpect(status().isCreated()));
    assertEquals(a, b); assertEquals(1, count("select count(*) from own_site_orders where tenant_id=?", s.a().tenant()));
    pubPost(url, order(s, "website", "http://spam.example")).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"));
    assertEquals(1, count("select count(*) from own_site_orders where tenant_id=?", s.a().tenant()), "the bot's order was not stored");
  }

  @Test void floodsAreStoppedPerPhoneAndPerKitchen() throws Exception {
    var s = shop(); var url = "/api/v1/public/order/" + s.slug() + "/orders";
    for (int i = 0; i < 5; i++) pubPost(url, order(s)).andExpect(status().isCreated());
    pubPost(url, order(s)).andExpect(status().isTooManyRequests());
    pubPost(url, order(s, "phone", "9123456780")).andExpect(status().isCreated());
    for (int i = 0; i < 25; i++) jdbc.update("insert into own_site_orders(tenant_id,outlet_id,order_type,customer_name,customer_phone,lines) values (?,?,'TAKEAWAY','Bulk','9000000000', '[{\"menuItemId\":\"" + s.item() + "\",\"quantity\":\"1\"}]'::jsonb)", s.a().tenant(), s.a().outlet());
    pubPost(url, order(s, "phone", "9234567801")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BUSY"));
  }

  @Test void oneRestaurantNeverSeesOrActsOnAnothersOrders() throws Exception {
    var s = shop(); var t = shop(); var id = send(s);
    get(t.a(), "/api/v1/own-orders?outletId=" + s.a().outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    post(t.a(), "/api/v1/own-orders/" + id + "/accept", Map.of()).andExpect(status().isNotFound());
    post(t.a(), "/api/v1/own-orders/" + id + "/reject", Map.of("reason", "nope nope")).andExpect(status().isNotFound());
    pub("/api/v1/public/order/" + t.slug() + "/orders/" + id).andExpect(status().isNotFound());
    var kitchen = staff(s.a(), "KITCHEN");
    get(kitchen, "/api/v1/own-orders?outletId=" + s.a().outlet()).andExpect(status().isForbidden()); post(kitchen, "/api/v1/own-orders/" + id + "/accept", Map.of()).andExpect(status().isForbidden());
    mvc.perform(MockMvcRequestBuilders.get("/api/v1/own-orders?outletId=" + s.a().outlet())).andExpect(status().isUnauthorized());
  }

  @Test void whenTheSubscriptionEndsTheLinkStopsAndStaffCannotAcceptMore() throws Exception {
    var s = shop(); var id = send(s);
    jdbc.update("update subscriptions set trial_ends_at = now() - interval '30 days' where tenant_id=?", s.a().tenant());
    try {
      pub("/api/v1/public/order/" + s.slug()).andExpect(status().isNotFound());
      post(s.a(), "/api/v1/own-orders/" + id + "/accept", Map.of()).andExpect(status().isPaymentRequired());
    } finally { jdbc.update("update subscriptions set trial_ends_at = now() + interval '5 days' where tenant_id=?", s.a().tenant()); }
  }

  @Test void autoAcceptSendsTheOrderStraightToTheKitchen() throws Exception {
    var s = shop("autoAccept", true);
    pubPost("/api/v1/public/order/" + s.slug() + "/orders", order(s)).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("ACCEPTED"));
    get(s.a(), "/api/v1/own-orders?outletId=" + s.a().outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    assertEquals(1, count("select count(*) from orders where tenant_id=?", s.a().tenant()));
    assertEquals(1, count("select count(*) from own_site_orders where tenant_id=? and status='ACCEPTED'", s.a().tenant()));
  }
  @Test void withoutTheSwitchTheOrderStillWaits() throws Exception {
    var s = shop();
    pubPost("/api/v1/public/order/" + s.slug() + "/orders", order(s)).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"));
    assertEquals(0, count("select count(*) from orders where tenant_id=?", s.a().tenant()));
  }
}
