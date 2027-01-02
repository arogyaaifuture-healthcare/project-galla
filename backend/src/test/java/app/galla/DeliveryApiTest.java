package app.galla;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** PR B: delivery charges on bills, riders, the delivery board, rider location and the customer's tracking link. */
class DeliveryApiTest extends TenantApiBase {
  static final double LAT = 12.9716, LNG = 77.5946;   // 0.02 degrees of latitude is about 2.22 km, 0.05 about 5.56 km, 0.1 about 11.12 km
  record Fx(Acct a, UUID item) {}

  ResultActions put(Acct a, String url, Object body) throws Exception {
    return mvc.perform(MockMvcRequestBuilders.put(url).header("Authorization", "Bearer " + a.token()).contentType("application/json").content(json(body)));
  }
  Fx fixture() throws Exception {
    var a = register();
    jdbc.update("update outlets set prices_include_tax=false, round_off_mode='NONE', service_charge_percent=0 where id=?", a.outlet());
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Mains")).andExpect(status().isCreated()));
    var item = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Thali", "basePrice", "200.00")).andExpect(status().isCreated()));
    return new Fx(a, item);
  }
  void settings(Acct a, String mode, String flat, String freeAbove, String radius) throws Exception {
    var m = new HashMap<String, Object>(Map.of("mode", mode, "distanceFactor", "1.00", "latitude", LAT, "longitude", LNG));
    if (flat != null) m.put("flatCharge", flat); if (freeAbove != null) m.put("freeAbove", freeAbove); if (radius != null) m.put("maxRadiusKm", radius);
    put(a, "/api/v1/outlets/" + a.outlet() + "/delivery-settings", m).andExpect(status().isOk());
  }
  void slabs(Acct a) throws Exception {
    put(a, "/api/v1/outlets/" + a.outlet() + "/delivery-slabs", Map.of("slabs", List.of(Map.of("fromKm", "0", "toKm", "3", "charge", "30"), Map.of("fromKm", "3", "toKm", "6", "charge", "50")))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
  }
  UUID order(Fx f, double dLat, String qty) throws Exception {
    var o = id(post(f.a(), "/api/v1/orders", Map.of("outletId", f.a().outlet(), "orderType", "DELIVERY")).andExpect(status().isCreated()));
    post(f.a(), "/api/v1/orders/" + o + "/items", Map.of("menuItemId", f.item(), "quantity", qty)).andExpect(status().isCreated());
    put(f.a(), "/api/v1/orders/" + o + "/delivery", Map.of("customerName", "Karan", "customerPhone", "9811122233", "addressText", "12 MG Road", "destLat", LAT + dLat, "destLng", LNG)).andExpect(status().isOk());
    return o;
  }
  UUID delivery(Acct a, UUID order) throws Exception { return UUID.fromString(body(get(a, "/api/v1/orders/" + order + "/delivery").andExpect(status().isOk()).andReturn()).get("id").asText()); }
  BigDecimal charge(UUID bill) { return jdbc.queryForObject("select delivery_charge_total from bills where id=?", BigDecimal.class, bill); }
  BigDecimal total(UUID bill) { return jdbc.queryForObject("select grand_total from bills where id=?", BigDecimal.class, bill); }
  ResultActions bill(Acct a, UUID order) throws Exception { return post(a, "/api/v1/orders/" + order + "/bills", Map.of()); }

  @Test void settingsAndBandsAreCheckedAndSaved() throws Exception {
    var a = fixture().a(); var base = "/api/v1/outlets/" + a.outlet();
    put(a, base + "/delivery-settings", Map.of("mode", "DISTANCE_SLABS", "distanceFactor", "1.00")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("OUTLET_LOCATION_REQUIRED"));
    put(a, base + "/delivery-settings", Map.of("mode", "FLAT", "distanceFactor", "3.50")).andExpect(status().isUnprocessableEntity());
    settings(a, "DISTANCE_SLABS", null, null, "8");
    put(a, base + "/delivery-slabs", Map.of("slabs", List.of(Map.of("fromKm", "0", "toKm", "3", "charge", "30"), Map.of("fromKm", "2", "toKm", "5", "charge", "50")))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("SLABS_OVERLAP"));
    put(a, base + "/delivery-slabs", Map.of("slabs", List.of(Map.of("fromKm", "3", "toKm", "3", "charge", "30")))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("SLAB_INVALID"));
    slabs(a);
    get(a, base + "/delivery-settings").andExpect(jsonPath("$.mode").value("DISTANCE_SLABS")).andExpect(jsonPath("$.maxRadiusKm").exists());
    post(a, "/api/v1/delivery-charge/quote", Map.of("outletId", a.outlet(), "destLat", LAT + 0.02, "destLng", LNG)).andExpect(status().isOk()).andExpect(jsonPath("$.distanceKm").value("2.22")).andExpect(jsonPath("$.charge").value("30.00"));
    post(a, "/api/v1/delivery-charge/quote", Map.of("outletId", a.outlet(), "destLat", LAT + 0.05, "destLng", LNG)).andExpect(jsonPath("$.charge").value("50.00"));
    post(a, "/api/v1/delivery-charge/quote", Map.of("outletId", a.outlet(), "destLat", LAT + 0.1, "destLng", LNG)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OUT_OF_DELIVERY_RANGE"));
    var cashier = staff(a, "CASHIER");
    put(cashier, base + "/delivery-settings", Map.of("mode", "NONE", "distanceFactor", "1.00")).andExpect(status().isForbidden());
  }

  @Test void theChargeGoesOnTheBillOnceAndFollowsTheRules() throws Exception {
    var f = fixture(); var a = f.a();
    settings(a, "DISTANCE_SLABS", null, null, "8"); slabs(a);
    var o1 = order(f, 0.02, "1");
    var b1 = id(bill(a, o1).andExpect(status().isCreated()));
    assertEquals(0, new BigDecimal("30").compareTo(charge(b1)));
    assertEquals(0, new BigDecimal("230").compareTo(total(b1)));
    assertEquals(1, jdbc.queryForObject("select count(*) from bill_lines where bill_id=? and line_type='DELIVERY_CHARGE'", Integer.class, b1));
    post(a, "/api/v1/bills/" + b1 + "/void", Map.of("reason", "Test again")).andExpect(status().isOk());
    var b1b = id(bill(a, o1).andExpect(status().isCreated()));
    assertEquals(0, new BigDecimal("30").compareTo(charge(b1b)));

    settings(a, "DISTANCE_SLABS", null, "150", "8");
    var o2 = order(f, 0.02, "1");
    var free = id(bill(a, o2).andExpect(status().isCreated()));   // 200 is above the free-delivery amount of 150
    assertEquals(0, charge(free).signum());

    settings(a, "DISTANCE_SLABS", null, null, "5");
    var far = order(f, 0.1, "1");
    bill(a, far).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OUT_OF_DELIVERY_RANGE"));
    var d = delivery(a, far);
    var cashier = staff(a, "CASHIER");
    post(cashier, "/api/v1/deliveries/" + d + "/charge-override", Map.of("charge", "25", "reason", "Regular guest")).andExpect(status().isForbidden());
    post(a, "/api/v1/deliveries/" + d + "/charge-override", Map.of("charge", "25", "reason", "x")).andExpect(status().isUnprocessableEntity());
    post(a, "/api/v1/deliveries/" + d + "/charge-override", Map.of("charge", "25", "reason", "Regular guest")).andExpect(status().isOk());
    var billed = id(bill(a, far).andExpect(status().isCreated()));
    assertEquals(0, new BigDecimal("25").compareTo(charge(billed)));
    post(a, "/api/v1/deliveries/" + d + "/charge-override", Map.of("charge", "5", "reason", "Changed mind")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CHARGE_ALREADY_BILLED"));
    assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='DELIVERY_CHARGE_OVERRIDDEN'", Integer.class, a.tenant()));
  }

  @Test void flatChargeAndTakeawayOrdersAreUntouched() throws Exception {
    var f = fixture(); var a = f.a();
    settings(a, "FLAT", "40", null, null);
    var o = order(f, 0.02, "1");
    var b = id(bill(a, o).andExpect(status().isCreated()));
    assertEquals(0, new BigDecimal("40").compareTo(charge(b)));
    var take = id(post(a, "/api/v1/orders", Map.of("outletId", a.outlet(), "orderType", "TAKEAWAY")).andExpect(status().isCreated()));
    post(a, "/api/v1/orders/" + take + "/items", Map.of("menuItemId", f.item(), "quantity", "1")).andExpect(status().isCreated());
    put(a, "/api/v1/orders/" + take + "/delivery", Map.of("customerName", "K", "customerPhone", "9811122233", "addressText", "x")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("NOT_A_DELIVERY_ORDER"));
    assertEquals(0, charge(id(bill(a, take).andExpect(status().isCreated()))).signum());
  }

  @Test void aDeliveryGoesFromPlacedToDeliveredWithARiderAndACustomerLink() throws Exception {
    var f = fixture(); var a = f.a();
    settings(a, "NONE", null, null, null);
    var riderLogin = staff(a, "RIDER");
    var rider = id(post(a, "/api/v1/riders", Map.of("outletId", a.outlet(), "name", "Ravi Kumar", "phone", "9800011122", "riderType", "OWN", "userId", riderLogin.user())).andExpect(status().isOk()));
    post(a, "/api/v1/riders", Map.of("outletId", a.outlet(), "name", "P", "phone", "9800011123", "riderType", "PARTNER")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PARTNER_NAME_REQUIRED"));
    var o = order(f, 0.02, "1"); var d = delivery(a, o); var base = "/api/v1/deliveries/" + d;
    var token = body(get(a, base).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PLACED")).andReturn()).get("trackingToken").asText();
    post(a, base + "/status", Map.of("to", "READY")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ILLEGAL_TRANSITION"));
    post(a, base + "/assign", Map.of("riderId", rider)).andExpect(status().isConflict());
    post(a, base + "/status", Map.of("to", "PREPARING")).andExpect(status().isOk());
    post(a, base + "/status", Map.of("to", "READY")).andExpect(status().isOk());
    post(a, base + "/assign", Map.of("riderId", rider)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ASSIGNED")).andExpect(jsonPath("$.riderName").value("Ravi Kumar"));
    assertEquals("BUSY", jdbc.queryForObject("select status from riders where id=?", String.class, rider));

    var o2 = order(f, 0.02, "1"); var d2 = delivery(a, o2);
    post(a, "/api/v1/deliveries/" + d2 + "/status", Map.of("to", "PREPARING")).andExpect(status().isOk());
    post(a, "/api/v1/deliveries/" + d2 + "/status", Map.of("to", "READY")).andExpect(status().isOk());
    post(a, "/api/v1/deliveries/" + d2 + "/assign", Map.of("riderId", rider)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RIDER_NOT_AVAILABLE"));

    get(riderLogin, "/api/v1/rider/deliveries").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].customerPhone").value("9811122233"));
    post(riderLogin, "/api/v1/rider/deliveries/" + d + "/status", Map.of("to", "READY")).andExpect(status().isForbidden());
    post(riderLogin, "/api/v1/rider/deliveries/" + d2 + "/status", Map.of("to", "PICKED_UP")).andExpect(status().isForbidden());
    post(riderLogin, "/api/v1/rider/location", Map.of("deliveryId", d, "points", List.of(Map.of("latitude", LAT, "longitude", LNG, "recordedAt", Instant.now().toString())))).andExpect(status().isOk()).andExpect(jsonPath("$.saved").value(1));
    get(a, "/api/v1/deliveries/" + d + "/rider-location").andExpect(status().isOk()).andExpect(jsonPath("$.riderName").value("Ravi Kumar")).andExpect(jsonPath("$.location.latitude").exists());
    get(a, "/api/v1/deliveries/" + d2 + "/rider-location").andExpect(status().isOk()).andExpect(jsonPath("$.location").doesNotExist());
    post(riderLogin, "/api/v1/rider/deliveries/" + d + "/status", Map.of("to", "PICKED_UP")).andExpect(status().isOk());
    post(riderLogin, "/api/v1/rider/location", Map.of("deliveryId", d, "points", List.of(Map.of("latitude", LAT, "longitude", LNG, "recordedAt", Instant.now().toString())))).andExpect(status().isTooManyRequests());
    jdbc.update("update rider_locations set recorded_at = recorded_at - interval '20 seconds' where delivery_id=?", d);

    var track = mvc.perform(MockMvcRequestBuilders.get("/api/v1/public/track/" + token)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PICKED_UP")).andExpect(jsonPath("$.riderFirstName").value("Ravi"))
        .andExpect(jsonPath("$.riderLocation").exists()).andExpect(jsonPath("$.timeline.length()").value(5)).andReturn().getResponse().getContentAsString();
    assertFalse(track.contains("9811122233"), "the customer's phone must not be in the public page");
    assertFalse(track.contains("Karan"), "the customer's name must not be in the public page");
    mvc.perform(MockMvcRequestBuilders.get("/api/v1/public/track/nope")).andExpect(status().isNotFound());

    post(riderLogin, "/api/v1/rider/deliveries/" + d + "/status", Map.of("to", "FAILED")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("NOTE_REQUIRED"));
    post(riderLogin, "/api/v1/rider/deliveries/" + d + "/status", Map.of("to", "DELIVERED")).andExpect(status().isOk());
    assertEquals("AVAILABLE", jdbc.queryForObject("select status from riders where id=?", String.class, rider));
    post(a, base + "/status", Map.of("to", "CANCELLED", "note", "late")).andExpect(status().isConflict());
    jdbc.update("update deliveries set updated_at = now() - interval '3 hours' where id=?", d);
    mvc.perform(MockMvcRequestBuilders.get("/api/v1/public/track/" + token)).andExpect(status().isGone());
    get(a, "/api/v1/deliveries?outletId=" + a.outlet() + "&scope=active").andExpect(jsonPath("$.length()").value(1));
    get(a, "/api/v1/deliveries?outletId=" + a.outlet() + "&scope=recent").andExpect(jsonPath("$.length()").value(1));

    var other = register();
    get(other, base).andExpect(status().isNotFound());
    get(other, "/api/v1/deliveries?outletId=" + a.outlet()).andExpect(status().isNotFound());
  }

  @Test void unassigningFreesTheRiderAndCancelNeedsAReason() throws Exception {
    var f = fixture(); var a = f.a();
    var rider = id(post(a, "/api/v1/riders", Map.of("outletId", a.outlet(), "name", "Partner Pete", "phone", "9800011124", "riderType", "PARTNER", "partnerName", "FastGo")).andExpect(status().isOk()));
    var d = delivery(a, order(f, 0.02, "1")); var base = "/api/v1/deliveries/" + d;
    post(a, base + "/status", Map.of("to", "PREPARING")).andExpect(status().isOk());
    post(a, base + "/status", Map.of("to", "READY")).andExpect(status().isOk());
    post(a, base + "/assign", Map.of("riderId", rider)).andExpect(status().isOk());
    post(a, base + "/status", Map.of("to", "READY")).andExpect(status().isOk()).andExpect(jsonPath("$.riderId").doesNotExist());
    assertEquals("AVAILABLE", jdbc.queryForObject("select status from riders where id=?", String.class, rider));
    post(a, base + "/status", Map.of("to", "CANCELLED")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("NOTE_REQUIRED"));
    post(a, base + "/status", Map.of("to", "CANCELLED", "note", "Guest changed mind")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
  }

  UUID ready(Acct a, UUID order) throws Exception {
    var d = delivery(a, order);
    post(a, "/api/v1/deliveries/" + d + "/status", Map.of("to", "PREPARING")).andExpect(status().isOk());
    post(a, "/api/v1/deliveries/" + d + "/status", Map.of("to", "READY")).andExpect(status().isOk());
    return d;
  }
  int openOffers(UUID delivery) { return jdbc.queryForObject("select count(*) from delivery_offers where delivery_id=? and outcome='OFFERED'", Integer.class, delivery); }

  @Test void withOffersOffAReadyDeliveryIsNotOfferedAndTheRiderPageHasItsNumbers() throws Exception {
    var f = fixture(); var a = f.a(); settings(a, "NONE", null, null, null);
    var login = staff(a, "RIDER");
    post(a, "/api/v1/riders", Map.of("outletId", a.outlet(), "name", "Asha Rider", "phone", "9800011131", "riderType", "OWN", "userId", login.user())).andExpect(status().isOk());
    get(a, "/api/v1/outlets/" + a.outlet() + "/rider-offers").andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false)).andExpect(jsonPath("$.seconds").value(60));
    var d = ready(a, order(f, 0.02, "1"));
    assertEquals(0, openOffers(d));
    get(login, "/api/v1/rider/offers").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    get(login, "/api/v1/rider/summary").andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Asha Rider")).andExpect(jsonPath("$.deliveredToday").value(0)).andExpect(jsonPath("$.activeNow").value(0)).andExpect(jsonPath("$.ratingCount").value(0)).andExpect(jsonPath("$.rating").doesNotExist());
    post(login, "/api/v1/rider/offers/" + d + "/accept", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OFFER_GONE"));
    put(a, "/api/v1/outlets/" + a.outlet() + "/rider-offers", Map.of("enabled", true, "seconds", 5)).andExpect(status().isUnprocessableEntity());
  }

  @Test void aReadyDeliveryIsOfferedToOneFreeRiderAtATimeAndMovesOnWhenDeclinedOrUnanswered() throws Exception {
    var f = fixture(); var a = f.a(); settings(a, "NONE", null, null, null);
    var ashaLogin = staff(a, "RIDER"); var balaLogin = staff(a, "RIDER");
    var asha = id(post(a, "/api/v1/riders", Map.of("outletId", a.outlet(), "name", "Asha Rider", "phone", "9800011131", "riderType", "OWN", "userId", ashaLogin.user())).andExpect(status().isOk()));
    var bala = id(post(a, "/api/v1/riders", Map.of("outletId", a.outlet(), "name", "Bala Rider", "phone", "9800011132", "riderType", "OWN", "userId", balaLogin.user())).andExpect(status().isOk()));
    put(a, "/api/v1/outlets/" + a.outlet() + "/rider-offers", Map.of("enabled", true, "seconds", 60)).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true));

    var d = ready(a, order(f, 0.02, "1"));
    assertEquals(1, openOffers(d));
    get(a, "/api/v1/delivery-offers?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].riderName").value("Asha Rider"));
    get(ashaLogin, "/api/v1/rider/offers").andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].customerName").value("Karan")).andExpect(jsonPath("$[0].customerPhone").doesNotExist());
    get(balaLogin, "/api/v1/rider/offers").andExpect(jsonPath("$.length()").value(0));
    post(balaLogin, "/api/v1/rider/offers/" + d + "/accept", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OFFER_GONE"));

    post(ashaLogin, "/api/v1/rider/offers/" + d + "/decline", Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.ok").value(true));
    get(balaLogin, "/api/v1/rider/offers").andExpect(jsonPath("$.length()").value(1));
    get(ashaLogin, "/api/v1/rider/offers").andExpect(jsonPath("$.length()").value(0));
    post(balaLogin, "/api/v1/rider/offers/" + d + "/accept", Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ASSIGNED")).andExpect(jsonPath("$.riderName").value("Bala Rider"));
    assertEquals("BUSY", jdbc.queryForObject("select status from riders where id=?", String.class, bala));
    assertEquals(0, openOffers(d));
    get(balaLogin, "/api/v1/rider/summary").andExpect(jsonPath("$.activeNow").value(1)).andExpect(jsonPath("$.status").value("BUSY"));

    // the next delivery goes to Asha (Bala is busy); she does not answer in time, so the offer lapses and nobody else is free
    var d2 = ready(a, order(f, 0.02, "1"));
    assertEquals(1, openOffers(d2));
    jdbc.update("update delivery_offers set expires_at = now() - interval '1 second' where delivery_id=?", d2);
    get(ashaLogin, "/api/v1/rider/offers").andExpect(jsonPath("$.length()").value(0));
    post(ashaLogin, "/api/v1/rider/offers/" + d2 + "/accept", Map.of()).andExpect(status().isConflict());   // OFFER_EXPIRED, or OFFER_GONE when the 5-second timer got there first

    // the desk can still choose a rider by hand; that closes the open offer
    post(a, "/api/v1/deliveries/" + d2 + "/assign", Map.of("riderId", asha)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ASSIGNED"));
    assertEquals(0, openOffers(d2));

    // the numbers on the rider's page
    post(balaLogin, "/api/v1/rider/deliveries/" + d + "/status", Map.of("to", "PICKED_UP")).andExpect(status().isOk());
    post(balaLogin, "/api/v1/rider/deliveries/" + d + "/status", Map.of("to", "DELIVERED")).andExpect(status().isOk());
    get(balaLogin, "/api/v1/rider/summary").andExpect(jsonPath("$.deliveredToday").value(1)).andExpect(jsonPath("$.deliveredTotal").value(1)).andExpect(jsonPath("$.activeNow").value(0)).andExpect(jsonPath("$.status").value("AVAILABLE"));
  }
}
