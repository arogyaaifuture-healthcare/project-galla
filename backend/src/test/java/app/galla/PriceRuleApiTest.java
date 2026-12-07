package app.galla;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** Price rules: happy hour, lunch prices and delivery-only prices (plan 25.5, S19). */
class PriceRuleApiTest extends TenantApiBase {
  private static final String URL = "/api/v1/price-rules";

  private UUID category(Acct a, String name) throws Exception { return id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", name)).andExpect(status().isCreated())); }
  private UUID item(Acct a, UUID cat, String name) throws Exception { return id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", name, "basePrice", "100")).andExpect(status().isCreated())); }
  private Map<String, Object> rule(String name) {
    var m = new HashMap<String, Object>();
    m.put("name", name); m.put("scopeType", "ITEM"); m.put("weekdays", List.of(1, 2, 3, 4, 5, 6, 7)); m.put("startTime", "17:00"); m.put("endTime", "19:00");
    m.put("orderTypes", List.of("DINE_IN", "TAKEAWAY", "DELIVERY")); m.put("action", "PRICE_OVERRIDE"); m.put("price", "80"); return m;
  }
  private Map<String, Object> forItem(UUID item, String name) { var m = rule(name); m.put("menuItemId", item); return m; }
  private ResultActions put(Acct a, UUID id, Object body) throws Exception { return mvc.perform(MockMvcRequestBuilders.put(URL + "/" + id).header("Authorization", "Bearer " + a.token()).contentType(MediaType.APPLICATION_JSON).content(json(body))); }
  private ResultActions delete(Acct a, UUID id) throws Exception { return mvc.perform(MockMvcRequestBuilders.delete(URL + "/" + id).header("Authorization", "Bearer " + a.token())); }
  private ResultActions create(Acct a, Object body) throws Exception { return post(a, URL + "?outletId=" + a.outlet(), body); }
  private long version(Acct a) { return jdbc.queryForObject("select coalesce(max(version), 0) from outlet_menu_versions where outlet_id=?", Long.class, a.outlet()); }

  @Test void createListChangeAndDeleteBumpTheMenuVersionAndAreAudited() throws Exception {
    var a = register(); var cat = category(a, "Drinks"); var tea = item(a, cat, "Tea");
    long v0 = version(a);
    var id = id(create(a, forItem(tea, "Happy hour")).andExpect(status().isCreated()).andExpect(jsonPath("$.price").value("80.00")).andExpect(jsonPath("$.targetName").value("Tea")).andExpect(jsonPath("$.active").value(true)));
    assertEquals(v0 + 1, version(a));
    assertEquals(1, body(get(a, URL + "?outletId=" + a.outlet()).andExpect(status().isOk()).andReturn()).size());
    var changed = forItem(tea, "Happy hour 2"); changed.put("price", "70");
    put(a, id, changed).andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Happy hour 2")).andExpect(jsonPath("$.price").value("70.00"));
    assertEquals(v0 + 2, version(a));
    delete(a, id).andExpect(status().isNoContent());
    assertEquals(v0 + 3, version(a));
    assertEquals(0, body(get(a, URL + "?outletId=" + a.outlet()).andReturn()).size());
    assertEquals(3, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action like 'PRICE_RULE_%'", Integer.class, a.tenant()));
  }

  @Test void categoryRulesTakeOnlyAPercentAndSizeRulesNeedASize() throws Exception {
    var a = register(); var cat = category(a, "Mains"); var curry = item(a, cat, "Curry");
    var c = rule("Lunch 10%"); c.put("scopeType", "CATEGORY"); c.put("categoryId", cat);
    create(a, c).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("RULE_ACTION_MISMATCH"));
    c.put("action", "PERCENT_OFF"); c.remove("price"); c.put("percentOff", "10");
    create(a, c).andExpect(status().isCreated()).andExpect(jsonPath("$.percentOff").value("10.00"));
    var wrong = forItem(curry, "Both"); wrong.put("categoryId", cat);
    create(a, wrong).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("RULE_TARGET_MISMATCH"));
    var variant = UUID.randomUUID();
    jdbc.update("insert into item_variants (id, tenant_id, menu_item_id, name, price) values (?,?,?,?,?)", variant, a.tenant(), curry, "Half", 60);
    create(a, forItem(curry, "Fixed on sized")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("RULE_ITEM_HAS_SIZES"));
    var v = rule("Half price"); v.put("scopeType", "VARIANT"); v.put("variantId", variant);
    create(a, v).andExpect(status().isCreated()).andExpect(jsonPath("$.targetName").value("Curry - Half"));
  }

  @Test void badWindowsAndDatesAreRefusedAndOvernightWindowsAreAllowed() throws Exception {
    var a = register(); var tea = item(a, category(a, "Drinks"), "Tea");
    var same = forItem(tea, "Same"); same.put("endTime", "17:00");
    create(a, same).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("RULE_WINDOW_EMPTY"));
    var dates = forItem(tea, "Dates"); dates.put("validFrom", "2026-12-10"); dates.put("validTo", "2026-12-01");
    create(a, dates).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("RULE_DATES_INVALID"));
    var night = forItem(tea, "Night"); night.put("startTime", "22:00"); night.put("endTime", "02:00");
    create(a, night).andExpect(status().isCreated());
    var bad = forItem(tea, "Bad time"); bad.put("startTime", "25:00");
    create(a, bad).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
  }

  @Test void ruleCannotPointAtAnotherRestaurantsItemOrBeTouchedByThem() throws Exception {
    var a = register(); var b = register(); var theirs = item(b, category(b, "X"), "Theirs"); var mine = item(a, category(a, "Y"), "Mine");
    create(a, forItem(theirs, "Cross")).andExpect(status().isNotFound());
    var id = id(create(a, forItem(mine, "Mine")).andExpect(status().isCreated()));
    put(b, id, forItem(theirs, "Hijack")).andExpect(status().isNotFound());
    delete(b, id).andExpect(status().isNotFound());
    assertEquals(0, body(get(b, URL + "?outletId=" + b.outlet()).andReturn()).size());
  }

  @Test void onlyOwnerAndManagerCanUsePriceRules() throws Exception {
    var a = register(); var tea = item(a, category(a, "Drinks"), "Tea");
    var cashier = staff(a, "CASHIER"); var manager = staff(a, "MANAGER");
    get(cashier, URL + "?outletId=" + a.outlet()).andExpect(status().isForbidden());
    create(cashier, forItem(tea, "No")).andExpect(status().isForbidden());
    create(manager, forItem(tea, "Yes")).andExpect(status().isCreated());
  }

  @Test void rulesThatCoverTheSameItemAtTheSameTimeAreFlaggedAndSwitchedOffOnesAreNot() throws Exception {
    var a = register(); var tea = item(a, category(a, "Drinks"), "Tea");
    var first = id(create(a, forItem(tea, "Happy hour")).andExpect(status().isCreated()).andExpect(jsonPath("$.overlaps.length()").value(0)));
    var second = forItem(tea, "Evening special"); second.put("startTime", "18:00"); second.put("endTime", "20:00");
    create(a, second).andExpect(status().isCreated()).andExpect(jsonPath("$.overlaps[0].name").value("Happy hour")).andExpect(jsonPath("$.overlaps[0].winner").value("LOWER_PRICE"));
    var list = body(get(a, URL + "?outletId=" + a.outlet()).andReturn());
    for (var r : list) assertEquals(1, r.get("overlaps").size(), "both sides of the clash say so");
    var later = forItem(tea, "Late night"); later.put("startTime", "21:00"); later.put("endTime", "23:00");
    create(a, later).andExpect(status().isCreated()).andExpect(jsonPath("$.overlaps.length()").value(0));
    var off = forItem(tea, "Happy hour"); off.put("active", false);
    put(a, first, off).andExpect(status().isOk()).andExpect(jsonPath("$.overlaps.length()").value(0));
    for (var r : body(get(a, URL + "?outletId=" + a.outlet()).andReturn())) assertEquals(0, r.get("overlaps").size());
  }

  @Test void theCheckerSaysWhichPriceAnItemGetsAtAGivenDayAndTime() throws Exception {
    var a = register(); var cat = category(a, "Drinks"); var tea = item(a, cat, "Tea");
    var weekdaysOnly = forItem(tea, "Weekday tea"); weekdaysOnly.put("weekdays", List.of(1, 2, 3, 4, 5)); weekdaysOnly.put("orderTypes", List.of("DINE_IN"));
    var rid = id(create(a, weekdaysOnly).andExpect(status().isCreated()));
    var q = "/check?outletId=" + a.outlet() + "&menuItemId=" + tea + "&orderType=DINE_IN&at=";
    get(a, URL + q + "2026-12-07T18:00").andExpect(status().isOk()).andExpect(jsonPath("$.price").value("80.00")).andExpect(jsonPath("$.listPrice").value("100.00")).andExpect(jsonPath("$.ruleName").value("Weekday tea")).andExpect(jsonPath("$.ruleId").value(rid.toString()));   // a Monday
    get(a, URL + q + "2026-12-07T20:00").andExpect(jsonPath("$.price").value("100.00")).andExpect(jsonPath("$.ruleName").doesNotExist());
    get(a, URL + q + "2026-12-12T18:00").andExpect(jsonPath("$.price").value("100.00"));   // a Saturday
    get(a, URL + "/check?outletId=" + a.outlet() + "&menuItemId=" + tea + "&orderType=DELIVERY&at=2026-12-07T18:00").andExpect(jsonPath("$.price").value("100.00"));
    get(a, URL + "/check?outletId=" + a.outlet() + "&menuItemId=" + tea + "&orderType=BOGUS&at=2026-12-07T18:00").andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("ORDER_TYPE_INVALID"));
    assertEquals(0, jdbc.queryForObject("select count(*) from orders where tenant_id=?", Integer.class, a.tenant()), "checking stores nothing");
  }

  @Test void theCheckerNeedsASizeForSizedItemsAndRefusesOtherRestaurantsItems() throws Exception {
    var a = register(); var curry = item(a, category(a, "Mains"), "Curry"); var variant = UUID.randomUUID();
    jdbc.update("insert into item_variants (id, tenant_id, menu_item_id, name, price) values (?,?,?,?,?)", variant, a.tenant(), curry, "Half", 60);
    var v = rule("Half price"); v.put("scopeType", "VARIANT"); v.put("variantId", variant); v.put("price", "45"); create(a, v).andExpect(status().isCreated());
    var q = "/check?outletId=" + a.outlet() + "&menuItemId=" + curry + "&orderType=TAKEAWAY&at=2026-12-07T18:00";
    get(a, URL + q).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("VARIANT_REQUIRED"));
    get(a, URL + q + "&variantId=" + variant).andExpect(status().isOk()).andExpect(jsonPath("$.listPrice").value("60.00")).andExpect(jsonPath("$.price").value("45.00"));
    var b = register();
    get(b, URL + q).andExpect(status().isNotFound());
    get(staff(a, "CASHIER"), URL + q).andExpect(status().isForbidden());
  }

  @Test void anItemRuleAndACategoryRuleThatRunTogetherAreFlaggedWithWhoWins() throws Exception {
    var a = register(); var cat = category(a, "Drinks"); var tea = item(a, cat, "Tea");
    var pct = rule("Drinks 10%"); pct.put("scopeType", "CATEGORY"); pct.put("categoryId", cat); pct.put("action", "PERCENT_OFF"); pct.remove("price"); pct.put("percentOff", "10");
    id(create(a, pct).andExpect(status().isCreated()));
    create(a, forItem(tea, "Tea special")).andExpect(status().isCreated()).andExpect(jsonPath("$.overlaps[0].name").value("Drinks 10%")).andExpect(jsonPath("$.overlaps[0].winner").value("THIS"));
    var list = body(get(a, URL + "?outletId=" + a.outlet()).andReturn());
    for (var r : list) {
      assertEquals(1, r.get("overlaps").size());
      assertEquals(r.get("name").asText().equals("Tea special") ? "THIS" : "OTHER", r.get("overlaps").get(0).get("winner").asText(), "the more specific item rule wins when priorities are equal");
    }
    var other = register(); var o2 = category(other, "Mains"); var curry = item(other, o2, "Curry");
    var strongCat = rule("Mains 20%"); strongCat.put("scopeType", "CATEGORY"); strongCat.put("categoryId", o2); strongCat.put("action", "PERCENT_OFF"); strongCat.remove("price"); strongCat.put("percentOff", "20"); strongCat.put("priority", 9);
    create(other, strongCat).andExpect(status().isCreated());
    create(other, forItem(curry, "Curry price")).andExpect(status().isCreated()).andExpect(jsonPath("$.overlaps[0].winner").value("OTHER"));
  }

  @Test void aPercentRuleOnAnItemAndARuleOnOneOfItsSizesClashButAFixedItemPriceDoesNot() throws Exception {
    var a = register(); var curry = item(a, category(a, "Mains"), "Curry"); var plain = item(a, category(a, "Sides"), "Naan"); var variant = UUID.randomUUID();
    jdbc.update("insert into item_variants (id, tenant_id, menu_item_id, name, price) values (?,?,?,?,?)", variant, a.tenant(), curry, "Half", 60);
    var size = rule("Half price"); size.put("scopeType", "VARIANT"); size.put("variantId", variant); size.put("price", "45");
    id(create(a, size).andExpect(status().isCreated()));
    var pct = forItem(curry, "Curry 10%"); pct.put("action", "PERCENT_OFF"); pct.remove("price"); pct.put("percentOff", "10");
    create(a, pct).andExpect(status().isCreated()).andExpect(jsonPath("$.overlaps[0].name").value("Half price")).andExpect(jsonPath("$.overlaps[0].winner").value("OTHER"));
    create(a, forItem(plain, "Naan special")).andExpect(status().isCreated()).andExpect(jsonPath("$.overlaps.length()").value(0));
  }

  @Test void aRestaurantThatAlreadyHasAMenuVersionKeepsCountingFromIt() throws Exception {
    var a = register(); var tea = item(a, category(a, "Drinks"), "Tea");
    jdbc.update("insert into outlet_menu_versions(outlet_id, tenant_id, version) values (?,?,?) on conflict (outlet_id) do update set version = 5", a.outlet(), a.tenant(), 5);
    create(a, forItem(tea, "Happy hour")).andExpect(status().isCreated());
    assertEquals(6, version(a));
  }
}
