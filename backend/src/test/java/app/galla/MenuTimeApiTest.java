package app.galla;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** Menu times: a category in an active window is served only inside it; categories in no window are served all day. */
class MenuTimeApiTest extends TenantApiBase {
  private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");
  private UUID category(Acct a, String name) throws Exception { return id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", name)).andExpect(status().isCreated())); }
  private UUID item(Acct a, UUID cat, String name) throws Exception { return id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", name, "basePrice", "100")).andExpect(status().isCreated())); }
  private LocalTime nowInOutlet(Acct a) { return LocalTime.now(ZoneId.of(jdbc.queryForObject("select timezone from outlets where id=?", String.class, a.outlet()))); }
  private Map<String, Object> window(String name, String start, String end, UUID... cats) {
    var m = new HashMap<String, Object>(); m.put("name", name); m.put("weekdays", List.of(1, 2, 3, 4, 5, 6, 7)); m.put("startTime", start); m.put("endTime", end); m.put("categoryIds", List.of(cats)); return m;
  }
  /** A window that ended an hour ago and starts again in an hour: the category is not served right now. */
  private Map<String, Object> closedNow(Acct a, String name, UUID... cats) { var n = nowInOutlet(a); return window(name, n.plusHours(2).format(HHMM), n.plusHours(3).format(HHMM), cats); }
  /** Two windows that together cover every minute of every day. */
  private void openAllDay(Acct a, String name, UUID cat) throws Exception {
    post(a, "/api/v1/menu-times?outletId=" + a.outlet(), window(name, "00:00", "23:59", cat)).andExpect(status().isCreated());
    post(a, "/api/v1/menu-times?outletId=" + a.outlet(), window(name + " late", "23:59", "00:00", cat)).andExpect(status().isCreated());
  }
  private UUID order(Acct a) throws Exception { return id(post(a, "/api/v1/orders", Map.of("outletId", a.outlet(), "orderType", "TAKEAWAY")).andExpect(status().isCreated())); }
  private org.springframework.test.web.servlet.ResultActions add(Acct a, UUID order, UUID item) throws Exception { return post(a, "/api/v1/orders/" + order + "/items", Map.of("menuItemId", item, "quantity", "1")); }

  @Test void aCategoryOutsideItsWindowCannotBeOrderedAndAllDayCategoriesCan() throws Exception {
    var a = register(); var breakfast = category(a, "Breakfast"); var mains = category(a, "Mains"); var poha = item(a, breakfast, "Poha"); var curry = item(a, mains, "Curry");
    post(a, "/api/v1/menu-times?outletId=" + a.outlet(), closedNow(a, "Morning", breakfast)).andExpect(status().isCreated());
    var o = order(a);
    add(a, o, poha).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ITEM_NOT_SERVED_NOW")).andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Breakfast is not served right now")));
    add(a, o, curry).andExpect(status().isCreated());
  }
  @Test void aCategoryInsideItsWindowCanBeOrdered() throws Exception {
    var a = register(); var cat = category(a, "Lunch"); var thali = item(a, cat, "Thali"); openAllDay(a, "Lunch time", cat);
    add(a, order(a), thali).andExpect(status().isCreated());
  }
  @Test void aSwitchedOffWindowIsIgnored() throws Exception {
    var a = register(); var cat = category(a, "Breakfast"); var poha = item(a, cat, "Poha");
    var w = closedNow(a, "Morning", cat); w.put("active", false);
    post(a, "/api/v1/menu-times?outletId=" + a.outlet(), w).andExpect(status().isCreated());
    add(a, order(a), poha).andExpect(status().isCreated());
  }
  @Test void aCategoryInTwoWindowsIsServedWhenEitherIsOn() throws Exception {
    var a = register(); var cat = category(a, "Snacks"); var samosa = item(a, cat, "Samosa");
    post(a, "/api/v1/menu-times?outletId=" + a.outlet(), closedNow(a, "Later", cat)).andExpect(status().isCreated());
    add(a, order(a), samosa).andExpect(status().isConflict());
    openAllDay(a, "Always", cat);
    add(a, order(a), samosa).andExpect(status().isCreated());
  }
  @Test void thePosCatalogTellsTheOrderScreenWhichCategoriesAreServed() throws Exception {
    var a = register(); var breakfast = category(a, "Breakfast"); var mains = category(a, "Mains"); item(a, breakfast, "Poha"); item(a, mains, "Curry");
    var w = closedNow(a, "Morning", breakfast); post(a, "/api/v1/menu-times?outletId=" + a.outlet(), w).andExpect(status().isCreated());
    var cats = body(get(a, "/api/v1/catalog/pos?outletId=" + a.outlet()).andExpect(status().isOk()).andReturn()).get("categories");
    for (var c : cats) {
      if (c.get("name").asText().equals("Breakfast")) { assertFalse(c.get("servedNow").asBoolean()); assertTrue(c.get("servedDuring").asText().startsWith("Morning ")); }
      else { assertTrue(c.get("servedNow").asBoolean()); assertTrue(c.get("servedDuring").isNull()); }
    }
  }
  @Test void changingAWindowChangesTheCatalogVersion() throws Exception {
    var a = register(); var cat = category(a, "Breakfast"); item(a, cat, "Poha");
    String before = get(a, "/api/v1/catalog/pos?outletId=" + a.outlet()).andReturn().getResponse().getHeader("ETag");
    post(a, "/api/v1/menu-times?outletId=" + a.outlet(), closedNow(a, "Morning", cat)).andExpect(status().isCreated());
    assertNotEquals(before, get(a, "/api/v1/catalog/pos?outletId=" + a.outlet()).andReturn().getResponse().getHeader("ETag"));
  }
  @Test void listShowsNamesAndWhetherItIsOnNow() throws Exception {
    var a = register(); var cat = category(a, "Breakfast"); var other = category(a, "Brunch");
    post(a, "/api/v1/menu-times?outletId=" + a.outlet(), closedNow(a, "Morning", cat, other)).andExpect(status().isCreated());
    openAllDay(a, "Always", cat);
    var list = body(get(a, "/api/v1/menu-times?outletId=" + a.outlet()).andExpect(status().isOk()).andReturn());
    assertEquals(3, list.size());
    for (var w : list) if (w.get("name").asText().equals("Morning")) { assertFalse(w.get("activeNow").asBoolean()); assertEquals(2, w.get("categoryNames").size()); assertEquals(2, w.get("categoryIds").size()); }
    assertTrue(list.toString().contains("\"activeNow\":true"));
  }
  @Test void validationAndOwnership() throws Exception {
    var a = register(); var cat = category(a, "Breakfast"); var b = register(); var foreign = category(b, "Foreign");
    post(a, "/api/v1/menu-times?outletId=" + a.outlet(), window("Same", "08:00", "08:00", cat)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("MENU_TIME_EMPTY"));
    post(a, "/api/v1/menu-times?outletId=" + a.outlet(), window("Bad", "8am", "11:00", cat)).andExpect(status().isUnprocessableEntity());
    post(a, "/api/v1/menu-times?outletId=" + a.outlet(), window("No cats", "08:00", "11:00")).andExpect(status().isUnprocessableEntity());
    post(a, "/api/v1/menu-times?outletId=" + a.outlet(), window("Other", "08:00", "11:00", foreign)).andExpect(status().isNotFound());
    post(a, "/api/v1/menu-times?outletId=" + a.outlet(), window("Morning", "08:00", "11:00", cat)).andExpect(status().isCreated());
    post(a, "/api/v1/menu-times?outletId=" + a.outlet(), window("morning", "12:00", "13:00", cat)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MENU_TIME_NAME_TAKEN"));
  }
  @Test void overnightWindowIsOnAfterMidnight() throws Exception {
    var a = register(); var cat = category(a, "Late night"); var snack = item(a, cat, "Maggi");
    var n = nowInOutlet(a);   // started an hour ago, ends in an hour: crosses midnight when near it, and is on either way
    post(a, "/api/v1/menu-times?outletId=" + a.outlet(), window("Late", n.minusHours(1).format(HHMM), n.plusHours(1).format(HHMM), cat)).andExpect(status().isCreated());
    add(a, order(a), snack).andExpect(status().isCreated());
  }
  @Test void editAndDeleteWorkAndAreAudited() throws Exception {
    var a = register(); var cat = category(a, "Breakfast"); var poha = item(a, cat, "Poha");
    var id = id(post(a, "/api/v1/menu-times?outletId=" + a.outlet(), closedNow(a, "Morning", cat)).andExpect(status().isCreated()));
    add(a, order(a), poha).andExpect(status().isConflict());
    var all = window("Morning", "00:00", "23:59", cat);
    mvc.perform(MockMvcRequestBuilders.put("/api/v1/menu-times/" + id).header("Authorization", "Bearer " + a.token()).contentType(MediaType.APPLICATION_JSON).content(json(all))).andExpect(status().isOk());
    post(a, "/api/v1/menu-times?outletId=" + a.outlet(), window("Late", "23:59", "00:00", cat)).andExpect(status().isCreated());
    add(a, order(a), poha).andExpect(status().isCreated());
    mvc.perform(MockMvcRequestBuilders.delete("/api/v1/menu-times/" + id).header("Authorization", "Bearer " + a.token())).andExpect(status().isNoContent());
    mvc.perform(MockMvcRequestBuilders.delete("/api/v1/menu-times/" + id).header("Authorization", "Bearer " + a.token())).andExpect(status().isNotFound());
    for (var action : List.of("MENU_TIME_CREATED", "MENU_TIME_CHANGED", "MENU_TIME_DELETED"))
      assertTrue(jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action=?", Integer.class, a.tenant(), action) >= 1, action);
  }
  @Test void onlyOwnerAndManagerMayManageTimes() throws Exception {
    var a = register(); var cat = category(a, "Breakfast"); var cashier = staff(a, "CASHIER"); var manager = staff(a, "MANAGER");
    get(cashier, "/api/v1/menu-times?outletId=" + a.outlet()).andExpect(status().isForbidden());
    post(cashier, "/api/v1/menu-times?outletId=" + a.outlet(), closedNow(a, "X", cat)).andExpect(status().isForbidden());
    post(manager, "/api/v1/menu-times?outletId=" + a.outlet(), closedNow(a, "Y", cat)).andExpect(status().isCreated());
  }
  @Test void anotherRestaurantCannotSeeOrChangeTheseTimes() throws Exception {
    var a = register(); var cat = category(a, "Breakfast"); var id = id(post(a, "/api/v1/menu-times?outletId=" + a.outlet(), closedNow(a, "Morning", cat)).andExpect(status().isCreated()));
    var b = register();
    mvc.perform(MockMvcRequestBuilders.delete("/api/v1/menu-times/" + id).header("Authorization", "Bearer " + b.token())).andExpect(status().isNotFound());
    assertEquals(0, body(get(b, "/api/v1/menu-times?outletId=" + b.outlet()).andReturn()).size());
  }
}
