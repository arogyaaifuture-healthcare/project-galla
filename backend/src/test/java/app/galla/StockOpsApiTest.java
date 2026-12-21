package app.galla;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** Stock transfers, prep-item production, CSV import, food cost and the low-stock email. */
class StockOpsApiTest extends TenantApiBase {
  ResultActions put(Acct a, String url, Object body) throws Exception {
    return mvc.perform(MockMvcRequestBuilders.put(url).header("Authorization", "Bearer " + a.token()).contentType("application/json").content(json(body)));
  }
  UUID item(Acct a, String name, String base, String purchase, String kind, Object reorder) throws Exception {
    var m = new HashMap<String, Object>(Map.of("name", name, "baseUnit", base, "purchaseUnit", purchase));
    if (kind != null) m.put("itemKind", kind);
    if (reorder != null) m.put("reorderLevel", reorder);
    return id(post(a, "/api/v1/inventory/items", m).andExpect(status().isCreated()));
  }
  void opening(Acct a, UUID item, Object qty, String unit, Object price) throws Exception {
    post(a, "/api/v1/inventory/opening", Map.of("outletId", a.outlet(), "stockItemId", item, "quantity", qty, "unit", unit, "unitPrice", price)).andExpect(status().isCreated());
  }
  BigDecimal onHand(Acct a, UUID outlet, UUID item) throws Exception {
    var arr = body(get(a, "/api/v1/inventory/items?outletId=" + outlet).andExpect(status().isOk()).andReturn());
    for (var n : arr) if (n.get("id").asText().equals(item.toString())) return new BigDecimal(n.get("onHand").asText());
    return fail("item not listed");
  }
  UUID branch(Acct a) {
    return jdbc.queryForObject("insert into outlets (tenant_id, code, name, country_code, timezone, currency_code, currency_symbol, prices_include_tax, fiscal_year_start_month) "
        + "select tenant_id, 'B2', 'Branch', country_code, timezone, currency_code, currency_symbol, prices_include_tax, fiscal_year_start_month from outlets where id = ? returning id", UUID.class, a.outlet());
  }
  Map<String, Object> line(UUID item, Object qty, String unit) { return Map.of("stockItemId", item, "quantity", qty, "unit", unit); }
  void same(String what, String expected, BigDecimal actual) { assertEquals(0, new BigDecimal(expected).compareTo(actual), what + " expected " + expected + " but was " + actual); }

  @Test void transferMovesStockAtCostAndShowsShortfall() throws Exception {
    var a = register(); var b = branch(a); var p = item(a, "Paneer", "g", "kg", null, null);
    opening(a, p, 5, "kg", 84);
    var t = id(post(a, "/api/v1/inventory/transfers", Map.of("fromOutletId", a.outlet(), "toOutletId", b, "lines", List.of(line(p, 1, "kg")))).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("DRAFT")));
    same("nothing moves on a draft", "5000", onHand(a, a.outlet(), p));
    post(a, "/api/v1/inventory/transfers/" + t + "/send", Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_TRANSIT"));
    same("sender after send", "4000", onHand(a, a.outlet(), p));
    post(a, "/api/v1/inventory/transfers/" + t + "/send", Map.of()).andExpect(status().isConflict());
    post(a, "/api/v1/inventory/transfers/" + t + "/receive", Map.of("arrived", List.of(line(p, 900, "g")))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RECEIVED")).andExpect(jsonPath("$.lines[0].qtyReceived").value(900));
    same("receiver", "900", onHand(a, b, p));
    var avg = jdbc.queryForObject("select avg_cost from stock_levels where outlet_id=? and stock_item_id=?", BigDecimal.class, b, p);
    assertEquals(0, avg.compareTo(new BigDecimal("0.084")), "arrives at the cost it left at");
    post(a, "/api/v1/inventory/transfers/" + t + "/receive", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_IN_TRANSIT"));
    get(a, "/api/v1/inventory/transfers?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
    get(a, "/api/v1/inventory/transfers/" + t).andExpect(status().isOk()).andExpect(jsonPath("$.number").value("TRF-000001"));
  }

  @Test void transferRulesAndCancel() throws Exception {
    var a = register(); var other = register(); var b = branch(a); var p = item(a, "Paneer", "g", "kg", null, null); var q = item(a, "Salt", "g", "kg", null, null);
    opening(a, p, 5, "kg", 84);
    post(a, "/api/v1/inventory/transfers", Map.of("fromOutletId", a.outlet(), "toOutletId", a.outlet(), "lines", List.of(line(p, 1, "kg")))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("SAME_OUTLET"));
    post(a, "/api/v1/inventory/transfers", Map.of("fromOutletId", a.outlet(), "toOutletId", b, "lines", List.of(line(p, 1, "kg"), line(p, 1, "kg")))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("DUPLICATE_ITEM"));
    post(a, "/api/v1/inventory/transfers", Map.of("fromOutletId", a.outlet(), "toOutletId", other.outlet(), "lines", List.of(line(p, 1, "kg")))).andExpect(status().isNotFound());
    var noCost = id(post(a, "/api/v1/inventory/transfers", Map.of("fromOutletId", a.outlet(), "toOutletId", b, "lines", List.of(line(q, 1, "kg")))).andExpect(status().isCreated()));
    post(a, "/api/v1/inventory/transfers/" + noCost + "/send", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COST_UNKNOWN"));
    var t = id(post(a, "/api/v1/inventory/transfers", Map.of("fromOutletId", a.outlet(), "toOutletId", b, "lines", List.of(line(p, 2, "kg")))).andExpect(status().isCreated()));
    post(a, "/api/v1/inventory/transfers/" + t + "/send", Map.of()).andExpect(status().isOk());
    same("sent", "3000", onHand(a, a.outlet(), p));
    post(a, "/api/v1/inventory/transfers/" + t + "/cancel", Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
    same("returned to the sender", "5000", onHand(a, a.outlet(), p));
    get(other, "/api/v1/inventory/transfers/" + t).andExpect(status().isNotFound());
    var cashier = staff(a, "CASHIER");
    get(cashier, "/api/v1/inventory/transfers?outletId=" + a.outlet()).andExpect(status().isForbidden());
  }

  @Test void prepItemsAreMadeFromRawItems() throws Exception {
    var a = register(); var flour = item(a, "Flour", "g", "kg", null, null); var gravy = item(a, "Gravy base", "g", "kg", "PREP", null); var sauce = item(a, "Sauce base", "g", "kg", "PREP", null);
    opening(a, flour, 10, "kg", 40);
    put(a, "/api/v1/inventory/prep-items/" + gravy + "/recipe", Map.of("yieldQuantity", 1, "yieldUnit", "kg", "lines", List.of(Map.of("stockItemId", flour, "quantity", 500, "unit", "g")))).andExpect(status().isOk());
    get(a, "/api/v1/inventory/prep-items").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
    put(a, "/api/v1/inventory/prep-items/" + gravy + "/recipe", Map.of("yieldQuantity", 1, "yieldUnit", "kg", "lines", List.of(Map.of("stockItemId", sauce, "quantity", 500, "unit", "g")))).andExpect(status().isUnprocessableEntity());
    put(a, "/api/v1/inventory/prep-items/" + flour + "/recipe", Map.of("yieldQuantity", 1, "yieldUnit", "kg", "lines", List.of(Map.of("stockItemId", flour, "quantity", 500, "unit", "g")))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("NOT_A_PREP_ITEM"));
    post(a, "/api/v1/inventory/production", Map.of("outletId", a.outlet(), "prepItemId", sauce, "batches", 1)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NO_PREP_RECIPE"));
    post(a, "/api/v1/inventory/production", Map.of("outletId", a.outlet(), "prepItemId", gravy, "batches", 2)).andExpect(status().isCreated()).andExpect(jsonPath("$.number").value("PRD-000001"));
    same("flour used", "9000", onHand(a, a.outlet(), flour));
    same("gravy made", "2000", onHand(a, a.outlet(), gravy));
    var avg = jdbc.queryForObject("select avg_cost from stock_levels where outlet_id=? and stock_item_id=?", BigDecimal.class, a.outlet(), gravy);
    assertTrue(avg.subtract(new BigDecimal("0.02")).abs().compareTo(new BigDecimal("0.0001")) < 0, "gravy costs what its flour cost: " + avg);
    post(a, "/api/v1/inventory/production", Map.of("outletId", a.outlet(), "prepItemId", gravy, "batches", 1, "actualOutput", 900, "actualUnit", "g")).andExpect(status().isCreated());
    get(a, "/api/v1/inventory/production?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
  }

  @Test void csvImportChecksEverythingBeforeWriting() throws Exception {
    var a = register();
    var bad = "name,base_unit,purchase_unit,purchase_to_base\nRice,g,kg,\nEggs,pcs,crate,\n";
    post(a, "/api/v1/inventory/import/items", Map.of("csv", bad, "dryRun", false)).andExpect(status().isOk()).andExpect(jsonPath("$.errors.length()").value(1)).andExpect(jsonPath("$.errors[0].row").value(3)).andExpect(jsonPath("$.created").value(0));
    get(a, "/api/v1/inventory/items?outletId=" + a.outlet()).andExpect(jsonPath("$.length()").value(0));
    var ok = "name,base_unit,purchase_unit,category\nRice,g,kg,Grains\nOil,ml,l,Grains\n";
    post(a, "/api/v1/inventory/import/items", Map.of("csv", ok, "dryRun", true)).andExpect(status().isOk()).andExpect(jsonPath("$.errors.length()").value(0)).andExpect(jsonPath("$.dryRun").value(true));
    get(a, "/api/v1/inventory/items?outletId=" + a.outlet()).andExpect(jsonPath("$.length()").value(0));
    post(a, "/api/v1/inventory/import/items", Map.of("csv", ok, "dryRun", false)).andExpect(status().isOk()).andExpect(jsonPath("$.created").value(2));
    get(a, "/api/v1/inventory/items?outletId=" + a.outlet()).andExpect(jsonPath("$.length()").value(2));
    assertEquals(1, jdbc.queryForObject("select count(*) from stock_categories where tenant_id=? and name='Grains'", Integer.class, a.tenant()), "the category is made once");
    post(a, "/api/v1/inventory/import/opening?outletId=" + a.outlet(), Map.of("csv", "item,quantity,unit,unit_price\nRice,5,kg,60\n", "dryRun", false)).andExpect(status().isOk()).andExpect(jsonPath("$.errors.length()").value(0));
    var rice = jdbc.queryForObject("select id from stock_items where tenant_id=? and name='Rice'", UUID.class, a.tenant());
    same("opening stock", "5000", onHand(a, a.outlet(), rice));
    post(a, "/api/v1/inventory/import/opening?outletId=" + a.outlet(), Map.of("csv", "item,quantity,unit,unit_price\nNothing,1,kg,5\n", "dryRun", true)).andExpect(jsonPath("$.errors.length()").value(1));
    post(a, "/api/v1/inventory/import/items", Map.of("csv", "title\nx\n", "dryRun", true)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("CSV_HEADER"));
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Mains")).andExpect(status().isCreated()));
    id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Rice Bowl", "basePrice", "100.00")).andExpect(status().isCreated()));
    post(a, "/api/v1/inventory/import/recipes?outletId=" + a.outlet(), Map.of("csv", "menu_item,ingredient,quantity,unit\nRice Bowl,Rice,150,g\n", "dryRun", false)).andExpect(status().isOk()).andExpect(jsonPath("$.errors.length()").value(0));
    var cost = body(get(a, "/api/v1/inventory/reports/food-cost?outletId=" + a.outlet()).andExpect(status().isOk()).andReturn());
    assertEquals(1, cost.size());
    same("150 g of rice at 0.06", "9.00", new BigDecimal(cost.get(0).get("cost").asText()));
    same("food cost percent", "9.0", new BigDecimal(cost.get(0).get("foodCostPercent").asText()));
    var cashier = staff(a, "CASHIER");
    post(cashier, "/api/v1/inventory/import/items", Map.of("csv", ok, "dryRun", true)).andExpect(status().isForbidden());
  }

  @Test void foodCostShowsCostAgainstPrice() throws Exception {
    var a = register(); var p = item(a, "Paneer", "g", "kg", null, null); var unpriced = item(a, "Mint", "g", "kg", null, null);
    opening(a, p, 5, "kg", 84);
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Starters")).andExpect(status().isCreated()));
    var tikka = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Paneer Tikka", "basePrice", "200.00")).andExpect(status().isCreated()));
    var chutney = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Chutney", "basePrice", "20.00")).andExpect(status().isCreated()));
    id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "No recipe", "basePrice", "50.00")).andExpect(status().isCreated()));
    put(a, "/api/v1/inventory/recipes/MENU_ITEM/" + tikka + "?outletId=" + a.outlet(), Map.of("lines", List.of(Map.of("stockItemId", p, "quantity", "100", "unit", "g")))).andExpect(status().isOk());
    put(a, "/api/v1/inventory/recipes/MENU_ITEM/" + chutney + "?outletId=" + a.outlet(), Map.of("lines", List.of(Map.of("stockItemId", unpriced, "quantity", "10", "unit", "g")))).andExpect(status().isOk());
    var rows = body(get(a, "/api/v1/inventory/reports/food-cost?outletId=" + a.outlet()).andExpect(status().isOk()).andReturn());
    assertEquals(2, rows.size(), "only dishes with a recipe");
    for (var r : rows) {
      if (r.get("name").asText().equals("Paneer Tikka")) { same("cost", "8.40", new BigDecimal(r.get("cost").asText())); same("percent", "4.2", new BigDecimal(r.get("foodCostPercent").asText())); assertTrue(r.get("costComplete").asBoolean()); }
      else assertFalse(r.get("costComplete").asBoolean(), "no price known for mint yet");
    }
    get(a, "/api/v1/inventory/reports/food-cost?outletId=" + UUID.randomUUID()).andExpect(status().isNotFound());
  }

  @Test void menuProfitListsDishesWithoutGuessingCosts() throws Exception {
    var a = register(); var p = item(a, "Paneer", "g", "kg", null, null);
    opening(a, p, 5, "kg", 84);
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Starters")).andExpect(status().isCreated()));
    var tikka = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Paneer Tikka", "basePrice", "200.00")).andExpect(status().isCreated()));
    id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "No recipe", "basePrice", "50.00")).andExpect(status().isCreated()));
    put(a, "/api/v1/inventory/recipes/MENU_ITEM/" + tikka + "?outletId=" + a.outlet(), Map.of("lines", List.of(Map.of("stockItemId", p, "quantity", "100", "unit", "g")))).andExpect(status().isOk());
    var r = body(get(a, "/api/v1/inventory/reports/menu-profit?outletId=" + a.outlet() + "&days=30").andExpect(status().isOk()).andReturn());
    assertEquals(30, r.get("days").asInt());
    assertFalse(r.get("enoughData").asBoolean(), "two dishes and no sales are too few to compare");
    var rows = r.get("rows");
    assertEquals(2, rows.size());
    for (var row : rows) {
      if (row.get("name").asText().equals("Paneer Tikka")) assertEquals("NO_SALES", row.get("group").asText());
      else assertEquals("COST_UNKNOWN", row.get("group").asText());
    }
    get(a, "/api/v1/inventory/reports/menu-profit?outletId=" + a.outlet() + "&days=9999").andExpect(status().isOk()).andExpect(jsonPath("$.days").value(365));
    get(a, "/api/v1/inventory/reports/menu-profit?outletId=" + UUID.randomUUID()).andExpect(status().isNotFound());
    get(staff(a, "CASHIER"), "/api/v1/inventory/reports/menu-profit?outletId=" + a.outlet()).andExpect(status().isForbidden());
  }

  @Test void lowStockEmailGoesToChosenAddressesOncePerRequest() throws Exception {
    var a = register(); var p = item(a, "Paneer", "g", "kg", null, 6000);
    get(a, "/api/v1/inventory/low-stock-alert?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true)).andExpect(jsonPath("$.recipients.length()").value(0));
    opening(a, p, 5, "kg", 84);
    put(a, "/api/v1/inventory/low-stock-alert?outletId=" + a.outlet(), Map.of("enabled", true, "recipients", List.of("Chef@T.io", "chef@t.io", "buyer@t.io"))).andExpect(status().isOk()).andExpect(jsonPath("$.recipients.length()").value(2));
    post(a, "/api/v1/inventory/low-stock-alert/send?outletId=" + a.outlet(), Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.lowItems").value(1)).andExpect(jsonPath("$.emailsQueued").value(2));
    assertEquals(2, jdbc.queryForObject("select count(*) from notification_outbox where tenant_id=? and template_code='LOW_STOCK'", Integer.class, a.tenant()));
    var payload = jdbc.queryForObject("select payload::text from notification_outbox where tenant_id=? and template_code='LOW_STOCK' limit 1", String.class, a.tenant());
    var vars = new HashMap<String, String>();
    om.readTree(payload).fields().forEachRemaining(e -> vars.put(e.getKey(), e.getValue().asText()));
    var mail = app.galla.notify.EmailTemplates.render("LOW_STOCK", vars);
    assertTrue(mail.body().contains("Paneer"), mail.body());
    put(a, "/api/v1/inventory/low-stock-alert?outletId=" + a.outlet(), Map.of("enabled", false, "recipients", List.of("not-an-email"))).andExpect(status().isUnprocessableEntity());
    var cashier = staff(a, "CASHIER");
    put(cashier, "/api/v1/inventory/low-stock-alert?outletId=" + a.outlet(), Map.of("enabled", false, "recipients", List.of())).andExpect(status().isForbidden());
  }
}
