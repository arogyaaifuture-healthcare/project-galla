package app.galla;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** A running price rule sets the price of a line when it is added; later edits to the rule never touch lines already on the order (plan 25.5). */
class PriceRuleApplyApiTest extends TenantApiBase {
  private UUID category(Acct a, String name) throws Exception { return id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", name)).andExpect(status().isCreated())); }
  private UUID item(Acct a, UUID cat, String name) throws Exception { return id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", name, "basePrice", "100")).andExpect(status().isCreated())); }
  private Map<String, Object> rule(String name, String action, String amount) {
    var m = new HashMap<String, Object>();
    m.put("name", name); m.put("weekdays", List.of(1, 2, 3, 4, 5, 6, 7)); m.put("startTime", "00:00"); m.put("endTime", "23:59"); m.put("orderTypes", List.of("DINE_IN", "TAKEAWAY", "DELIVERY"));
    m.put("action", action); m.put(switch (action) { case "PRICE_OVERRIDE" -> "price"; case "PERCENT_MORE" -> "percentMore"; default -> "percentOff"; }, amount); return m;
  }
  private UUID itemRule(Acct a, UUID item, Map<String, Object> m) throws Exception { m.put("scopeType", "ITEM"); m.put("menuItemId", item); return save(a, m); }
  /** Saves the rule, plus a twin that runs 23:59 to 00:00, so the rule really covers every minute and the test cannot fail at midnight. Returns the first rule's id. */
  private UUID save(Acct a, Map<String, Object> m) throws Exception {
    var first = id(post(a, "/api/v1/price-rules?outletId=" + a.outlet(), m).andExpect(status().isCreated()));
    if ("00:00".equals(m.get("startTime")) && "23:59".equals(m.get("endTime"))) {
      var twin = new HashMap<>(m); twin.put("startTime", "23:59"); twin.put("endTime", "00:00"); post(a, "/api/v1/price-rules?outletId=" + a.outlet(), twin).andExpect(status().isCreated());
    }
    return first;
  }
  private UUID area(Acct a, String name) throws Exception { return id(post(a, "/api/v1/floor/areas", Map.of("outletId", a.outlet(), "name", name)).andExpect(status().isCreated())); }
  private UUID table(Acct a, UUID area, String name) throws Exception { return id(post(a, "/api/v1/floor/tables", Map.of("outletId", a.outlet(), "areaId", area, "name", name, "capacity", 4)).andExpect(status().isCreated())); }
  private UUID seat(Acct a, UUID table) throws Exception { return id(post(a, "/api/v1/orders", Map.of("outletId", a.outlet(), "orderType", "DINE_IN", "tableId", table)).andExpect(status().isCreated())); }
  private Map<String, Object> dineIn(Map<String, Object> m) { m.put("orderTypes", List.of("DINE_IN")); return m; }
  private UUID order(Acct a, String type) throws Exception { return id(post(a, "/api/v1/orders", Map.of("outletId", a.outlet(), "orderType", type)).andExpect(status().isCreated())); }
  private com.fasterxml.jackson.databind.JsonNode add(Acct a, UUID order, UUID item) throws Exception {
    return body(post(a, "/api/v1/orders/" + order + "/items", Map.of("menuItemId", item, "quantity", "2")).andExpect(status().isCreated()).andReturn()).get("items").get(0);
  }

  @Test void aRunningRuleSetsTheLinePriceAndKeepsTheListPrice() throws Exception {
    var a = register(); var tea = item(a, category(a, "Drinks"), "Tea");
    var rid = itemRule(a, tea, rule("Happy hour", "PRICE_OVERRIDE", "80"));
    var line = add(a, order(a, "TAKEAWAY"), tea);
    assertEquals("80.00", line.get("unitPrice").asText()); assertEquals("160.00", line.get("lineTotal").asText());
    assertEquals("100.00", line.get("listUnitPrice").asText()); assertEquals("Happy hour", line.get("priceRuleName").asText());
    var row = jdbc.queryForMap("select price_source, price_rule_id, list_unit_price from order_items where id=?", UUID.fromString(line.get("id").asText()));
    assertEquals("PRICE_RULE", row.get("price_source")); assertEquals(rid, row.get("price_rule_id"));
    assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='ORDER_ITEM_ADDED' and after_data::text like '%Happy hour%'", Integer.class, a.tenant()));
  }

  @Test void changingOrDeletingARuleLeavesExistingLinesAlone() throws Exception {
    var a = register(); var tea = item(a, category(a, "Drinks"), "Tea"); var rid = itemRule(a, tea, rule("Happy hour", "PRICE_OVERRIDE", "80"));
    var o = order(a, "TAKEAWAY"); var first = add(a, o, tea);
    var changed = rule("Happy hour", "PRICE_OVERRIDE", "50"); changed.put("scopeType", "ITEM"); changed.put("menuItemId", tea);
    mvc.perform(MockMvcRequestBuilders.put("/api/v1/price-rules/" + rid).header("Authorization", "Bearer " + a.token()).contentType(MediaType.APPLICATION_JSON).content(json(changed))).andExpect(status().isOk());
    var detail = body(get(a, "/api/v1/orders/" + o).andReturn()).get("items");
    assertEquals("80.00", detail.get(0).get("unitPrice").asText(), "the line keeps the price it was given");
    mvc.perform(MockMvcRequestBuilders.delete("/api/v1/price-rules/" + rid).header("Authorization", "Bearer " + a.token())).andExpect(status().isNoContent());
    assertEquals("80.00", body(get(a, "/api/v1/orders/" + o).andReturn()).get("items").get(0).get("unitPrice").asText());
    assertEquals("Happy hour", body(get(a, "/api/v1/orders/" + o).andReturn()).get("items").get(0).get("priceRuleName").asText());
    assertNotNull(first);
  }

  @Test void categoryPercentOffAndPriorityAndOrderTypeAreHonoured() throws Exception {
    var a = register(); var cat = category(a, "Mains"); var curry = item(a, cat, "Curry");
    var pct = rule("Lunch 10%", "PERCENT_OFF", "10"); pct.put("scopeType", "CATEGORY"); pct.put("categoryId", cat); save(a, pct);
    assertEquals("90.00", add(a, order(a, "TAKEAWAY"), curry).get("unitPrice").asText());
    var strong = rule("Manager special", "PRICE_OVERRIDE", "70"); strong.put("priority", 5); itemRule(a, curry, strong);
    assertEquals("70.00", add(a, order(a, "TAKEAWAY"), curry).get("unitPrice").asText(), "higher priority wins");
    var other = register(); var tea = item(other, category(other, "Drinks"), "Tea");
    var delivery = rule("Delivery only", "PRICE_OVERRIDE", "60"); delivery.put("orderTypes", List.of("DELIVERY")); itemRule(other, tea, delivery);
    assertEquals("100.00", add(other, order(other, "TAKEAWAY"), tea).get("unitPrice").asText(), "not a delivery order");
    assertEquals("60.00", add(other, order(other, "DELIVERY"), tea).get("unitPrice").asText());
  }

  @Test void expiredOrSwitchedOffRulesDoNotApply() throws Exception {
    var a = register(); var tea = item(a, category(a, "Drinks"), "Tea");
    var old = rule("Old", "PRICE_OVERRIDE", "10"); old.put("validFrom", "2020-01-01"); old.put("validTo", "2020-12-31"); itemRule(a, tea, old);
    var off = rule("Off", "PRICE_OVERRIDE", "10"); off.put("active", false); itemRule(a, tea, off);
    var line = add(a, order(a, "TAKEAWAY"), tea);
    assertEquals("100.00", line.get("unitPrice").asText()); assertTrue(line.get("priceRuleName").isNull());
    assertEquals("LIST", jdbc.queryForObject("select price_source from order_items where id=?", String.class, UUID.fromString(line.get("id").asText())));
  }

  @Test void theOrderScreenCatalogCarriesRulesAndItsEtagChangesWithThem() throws Exception {
    var a = register(); var tea = item(a, category(a, "Drinks"), "Tea");
    var before = get(a, "/api/v1/catalog/pos?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.priceRules.length()").value(0)).andReturn().getResponse().getHeader("ETag");
    itemRule(a, tea, rule("Happy hour", "PRICE_OVERRIDE", "80"));
    var r = get(a, "/api/v1/catalog/pos?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.priceRules.length()").value(2)).andExpect(jsonPath("$.priceRules[?(@.activeNow == true)]").isNotEmpty()).andReturn();   // the rule and its 23:59 twin
    assertNotEquals(before, r.getResponse().getHeader("ETag"));
  }

  @Test void aBillUsesTheRulePriceForTheLine() throws Exception {
    var a = register(); var tea = item(a, category(a, "Drinks"), "Tea"); itemRule(a, tea, rule("Happy hour", "PRICE_OVERRIDE", "80"));
    var o = order(a, "TAKEAWAY"); var line = add(a, o, tea);
    var preview = body(post(a, "/api/v1/orders/" + o + "/bills/preview", Map.of()).andExpect(status().isOk()).andReturn());
    assertEquals("160.00", preview.get("subtotal").asText()); assertEquals("160.00", preview.get("grandTotal").asText());
    var bill = body(post(a, "/api/v1/orders/" + o + "/bills", Map.of()).andExpect(status().isCreated()).andReturn());
    assertEquals("160.00", bill.get("grandTotal").asText());
    assertEquals("80.00", bill.get("lines").get(0).get("unitPrice").asText());
    assertEquals(line.get("id").asText(), bill.get("lines").get(0).get("orderItemId").asText());
  }

  @Test void aSurchargeForSomeTablesOnlyHitsThoseTables() throws Exception {
    var a = register(); var tea = item(a, category(a, "Drinks"), "Tea"); var hall = area(a, "Hall"); var t1 = table(a, hall, "T1"); var t2 = table(a, hall, "T2");
    var extra = dineIn(rule("Premium table", "PERCENT_MORE", "10")); extra.put("tableIds", List.of(t1));
    itemRule(a, tea, extra);
    var line = add(a, seat(a, t1), tea);
    assertEquals("110.00", line.get("unitPrice").asText()); assertEquals("100.00", line.get("listUnitPrice").asText()); assertEquals("Premium table", line.get("priceRuleName").asText());
    assertEquals("100.00", add(a, seat(a, t2), tea).get("unitPrice").asText(), "another table keeps the normal price");
    assertEquals("100.00", add(a, order(a, "TAKEAWAY"), tea).get("unitPrice").asText(), "no table, no surcharge");
  }

  @Test void aRuleForAnAreaCoversEveryTableInItAndACategoryCanTakeAPercentExtra() throws Exception {
    var a = register(); var cat = category(a, "Mains"); var curry = item(a, cat, "Curry"); var ac = area(a, "AC"); var open = area(a, "Garden");
    var t1 = table(a, ac, "A1"); var t2 = table(a, ac, "A2"); var t3 = table(a, open, "G1");
    var extra = dineIn(rule("AC extra", "PERCENT_MORE", "20")); extra.put("scopeType", "CATEGORY"); extra.put("categoryId", cat); extra.put("areaIds", List.of(ac)); save(a, extra);
    assertEquals("120.00", add(a, seat(a, t1), curry).get("unitPrice").asText()); assertEquals("120.00", add(a, seat(a, t2), curry).get("unitPrice").asText());
    assertEquals("100.00", add(a, seat(a, t3), curry).get("unitPrice").asText());
  }

  @Test void aRuleForNamedTablesBeatsAnEveryTableRuleEvenWhenItIsDearer() throws Exception {
    var a = register(); var tea = item(a, category(a, "Drinks"), "Tea"); var hall = area(a, "Hall"); var t1 = table(a, hall, "T1"); var t2 = table(a, hall, "T2");
    itemRule(a, tea, dineIn(rule("Everyone", "PRICE_OVERRIDE", "90")));
    var premium = dineIn(rule("Premium", "PERCENT_MORE", "10")); premium.put("tableIds", List.of(t1)); itemRule(a, tea, premium);
    assertEquals("110.00", add(a, seat(a, t1), tea).get("unitPrice").asText());
    assertEquals("90.00", add(a, seat(a, t2), tea).get("unitPrice").asText());
  }
}
