package app.galla;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** H8: the kitchen screen is told about a change within about a second instead of polling. */
class KitchenLiveApiTest extends TenantApiBase {
  UUID item(Acct a) throws Exception {
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Mains")).andExpect(status().isCreated()));
    return id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Thali", "basePrice", "200.00")).andExpect(status().isCreated()));
  }
  void sendOne(Acct a, UUID item) throws Exception {
    var o = id(post(a, "/api/v1/orders", Map.of("outletId", a.outlet(), "orderType", "TAKEAWAY")).andExpect(status().isCreated()));
    post(a, "/api/v1/orders/" + o + "/items", Map.of("menuItemId", item, "quantity", "1")).andExpect(status().isCreated());
    post(a, "/api/v1/orders/" + o + "/kots", Map.of()).andExpect(status().isCreated());
  }
  String live(Acct a, String since) throws Exception {
    return get(a, "/api/v1/kitchen/board/live?outletId=" + a.outlet() + (since == null ? "" : "&since=" + since)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  }

  @Test void firstCallAnswersAtOnceAndAStaleCodeGetsTheNewBoard() throws Exception {
    var a = register();
    var r = om.readTree(live(a, null));
    assertTrue(r.get("changed").asBoolean()); assertNotNull(r.get("board")); assertFalse(r.get("hash").asText().isBlank());
    var stale = om.readTree(live(a, "stale"));
    assertTrue(stale.get("changed").asBoolean());
    assertEquals(r.get("hash").asText(), stale.get("hash").asText());
  }

  @Test void aWaitingScreenIsToldWhenATicketArrives() throws Exception {
    var a = register(); var item = item(a); var kitchen = staff(a, "KITCHEN");
    var hash = om.readTree(live(kitchen, null)).get("hash").asText();
    var waiting = CompletableFuture.supplyAsync(() -> { try { return live(kitchen, hash); } catch (Exception e) { throw new IllegalStateException(e); } });
    Thread.sleep(1500);
    assertFalse(waiting.isDone(), "nothing changed yet, so it keeps waiting");
    sendOne(a, item);
    var r = om.readTree(waiting.get(15, TimeUnit.SECONDS));
    assertTrue(r.get("changed").asBoolean());
    assertNotEquals(hash, r.get("hash").asText());
    assertEquals(1, r.at("/board/stations/0/cards").size());
  }

  @Test void otherRolesAreRefusedAndAnotherRestaurantSeesNothing() throws Exception {
    var a = register(); var rider = staff(a, "RIDER"); var other = register();
    get(rider, "/api/v1/kitchen/board/live?outletId=" + a.outlet()).andExpect(status().isForbidden());
    sendOne(a, item(a));
    get(other, "/api/v1/kitchen/board/live?outletId=" + a.outlet()).andExpect(status().isNotFound());
  }
}
