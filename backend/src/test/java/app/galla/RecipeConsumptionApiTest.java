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

/** I2: recipes, and stock coming off automatically when a bill is paid. Paneer is bought at 84 per kg, so 0.084 per gram. */
class RecipeConsumptionApiTest extends TenantApiBase {
  record Fx(Acct a, UUID paneer, UUID tikka, UUID cat) {}

  ResultActions put(Acct a, String url, Object body) throws Exception {
    return mvc.perform(MockMvcRequestBuilders.put(url).header("Authorization", "Bearer " + a.token()).contentType("application/json").content(json(body)));
  }
  Fx fixture() throws Exception {
    var a = register();
    jdbc.update("update outlets set prices_include_tax=false, round_off_mode='NONE', service_charge_percent=0 where id=?", a.outlet());
    var paneer = id(post(a, "/api/v1/inventory/items", Map.of("name", "Paneer", "baseUnit", "g", "purchaseUnit", "kg")).andExpect(status().isCreated()));
    post(a, "/api/v1/inventory/opening", Map.of("outletId", a.outlet(), "stockItemId", paneer, "quantity", 5, "unit", "kg", "unitPrice", 84)).andExpect(status().isCreated());
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Starters")).andExpect(status().isCreated()));
    var tikka = menuItem(a, cat, "Paneer Tikka", "200.00");
    return new Fx(a, paneer, tikka, cat);
  }
  UUID menuItem(Acct a, UUID cat, String name, String price) throws Exception {
    return id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", name, "basePrice", price)).andExpect(status().isCreated()));
  }
  ResultActions recipe(Acct a, String type, UUID target, UUID stock, String qty, String unit, String wastage) throws Exception {
    var line = new HashMap<String, Object>(Map.of("stockItemId", stock, "quantity", qty, "unit", unit));
    if (wastage != null) line.put("wastagePercent", wastage);
    return put(a, "/api/v1/inventory/recipes/" + type + "/" + target + "?outletId=" + a.outlet(), Map.of("lines", List.of(line)));
  }
  UUID order(Acct a, UUID item, String qty, Map<String, Object> extra) throws Exception {
    var o = id(post(a, "/api/v1/orders", Map.of("outletId", a.outlet(), "orderType", "TAKEAWAY")).andExpect(status().isCreated()));
    var m = new HashMap<String, Object>(Map.of("menuItemId", item, "quantity", qty)); m.putAll(extra);
    post(a, "/api/v1/orders/" + o + "/items", m).andExpect(status().isCreated());
    return o;
  }
  UUID bill(Acct a, UUID order) throws Exception { return id(post(a, "/api/v1/orders/" + order + "/bills", Map.of()).andExpect(status().isCreated())); }
  void pay(Acct a, UUID bill) throws Exception {
    var total = jdbc.queryForObject("select grand_total from bills where id=?", BigDecimal.class, bill);
    post(a, "/api/v1/bills/" + bill + "/payments", Map.of("method", "CASH", "amount", total.toPlainString())).andExpect(status().isCreated());
  }
  UUID paid(Acct a, UUID item, String qty) throws Exception { var b = bill(a, order(a, item, qty, Map.of())); pay(a, b); return b; }
  BigDecimal onHand(Fx f) { return jdbc.queryForObject("select on_hand from stock_levels where outlet_id=? and stock_item_id=?", BigDecimal.class, f.a().outlet(), f.paneer()); }
  int movements(UUID bill, String kind) { return jdbc.queryForObject("select count(*) from stock_movements where kind=? and ref_id=?", Integer.class, kind, bill); }

  @Test void payingABillTakesOffTheRecipeQuantityWithWastageAtAverageCost() throws Exception {
    var f = fixture(); var a = f.a();
    recipe(a, "MENU_ITEM", f.tikka(), f.paneer(), "150", "g", "10").andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1))
        .andExpect(jsonPath("$.lines[0].grossBase").value(166.6667)).andExpect(jsonPath("$.lines[0].cost").value(14.0)).andExpect(jsonPath("$.foodCostPercent").value(7.0));
    var bill = paid(a, f.tikka(), "3");                                   // 3 x 150 g / 0.9 = 500 g
    assertEquals(0, new BigDecimal("4500").compareTo(onHand(f)));
    var m = jdbc.queryForMap("select quantity_base, unit_cost, cost_basis from stock_movements where kind='SALE' and ref_id=?", bill);
    assertEquals(0, new BigDecimal("-500").compareTo((BigDecimal) m.get("quantity_base")));
    assertEquals(0, new BigDecimal("0.084").compareTo((BigDecimal) m.get("unit_cost")));
    assertEquals("AVERAGE", m.get("cost_basis"));
    var c = jdbc.queryForMap("select status, covered_net_amount, uncovered_net_amount from stock_consumptions where bill_id=?", bill);
    assertEquals("APPLIED", c.get("status")); assertEquals(0, new BigDecimal("600").compareTo((BigDecimal) c.get("covered_net_amount")));
    post(a, "/api/v1/inventory/consumption/retry?outletId=" + a.outlet(), Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.processed").value(0));
    assertEquals(1, movements(bill, "SALE"));
  }

  @Test void anItemWithNoRecipeIsReportedAndNeverBlocksBilling() throws Exception {
    var f = fixture(); var a = f.a();
    var naan = menuItem(a, f.cat(), "Naan", "40.00");
    recipe(a, "MENU_ITEM", f.tikka(), f.paneer(), "100", "g", null).andExpect(status().isOk());
    var o = order(a, f.tikka(), "1", Map.of()); post(a, "/api/v1/orders/" + o + "/items", Map.of("menuItemId", naan, "quantity", "2")).andExpect(status().isCreated());
    var b = bill(a, o); pay(a, b);
    assertEquals(0, new BigDecimal("4900").compareTo(onHand(f)));
    var today = jdbc.queryForObject("select business_date from stock_consumptions where bill_id=?", java.sql.Date.class, b).toString();
    get(a, "/api/v1/inventory/recipes/no-recipe?outletId=" + a.outlet() + "&from=" + today + "&to=" + today).andExpect(status().isOk())
        .andExpect(jsonPath("$.rows[0].name").value("Naan")).andExpect(jsonPath("$.rows[0].reason").value("NO_RECIPE")).andExpect(jsonPath("$.coveragePercent").value(71.43));
  }

  @Test void anOutletWithNoRecipesTouchesNoStock() throws Exception {
    var f = fixture(); var b = paid(f.a(), f.tikka(), "2");
    assertEquals(0, jdbc.queryForObject("select count(*) from stock_consumptions where bill_id=?", Integer.class, b));
    assertEquals(0, new BigDecimal("5000").compareTo(onHand(f)));
  }

  @Test void aRecipeSavedAfterTheBillWasMadeDoesNotApplyToIt() throws Exception {
    var f = fixture(); var a = f.a();
    recipe(a, "MENU_ITEM", f.tikka(), f.paneer(), "100", "g", null).andExpect(status().isOk());
    var early = bill(a, order(a, f.tikka(), "1", Map.of()));
    recipe(a, "MENU_ITEM", f.tikka(), f.paneer(), "300", "g", null).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
    pay(a, early);                                                       // billed under version 1
    paid(a, f.tikka(), "1");                                             // billed under version 2
    assertEquals(0, new BigDecimal("4600").compareTo(onHand(f)));        // 5000 - 100 - 300
    assertEquals(1, jdbc.queryForObject("select count(*) from recipes where menu_item_id=? and status='ARCHIVED'", Integer.class, f.tikka()));
  }

  @Test void voidingPutsExactlyTheDeductedStockBackAtTheSameCost() throws Exception {
    var f = fixture(); var a = f.a();
    recipe(a, "MENU_ITEM", f.tikka(), f.paneer(), "150", "g", null).andExpect(status().isOk());
    var b = paid(a, f.tikka(), "2");
    assertEquals(0, new BigDecimal("4700").compareTo(onHand(f)));
    post(a, "/api/v1/bills/" + b + "/void", Map.of("reason", "Guest left without eating")).andExpect(status().isOk());
    assertEquals(0, new BigDecimal("5000").compareTo(onHand(f)));
    assertEquals("REVERSED", jdbc.queryForObject("select status from stock_consumptions where bill_id=?", String.class, b));
    assertEquals(0, new BigDecimal("0.084").compareTo(jdbc.queryForObject("select unit_cost from stock_movements where kind='SALE_REVERSAL' and ref_id=?", BigDecimal.class, b)));
  }

  @Test void aRestockedRefundReturnsOnlyThoseLinesAndAnUntickedRefundReturnsNothing() throws Exception {
    var f = fixture(); var a = f.a();
    recipe(a, "MENU_ITEM", f.tikka(), f.paneer(), "100", "g", null).andExpect(status().isOk());
    var b = paid(a, f.tikka(), "4");                                     // 400 g used
    var line = jdbc.queryForObject("select id from bill_lines where bill_id=? and line_type='ITEM'", UUID.class, b);
    post(a, "/api/v1/bills/" + b + "/credit-notes", Map.of("reasonCode", "WRONG_ITEM", "reason", "Wrong dish served", "refundMethod", "CASH", "lines", List.of(Map.of("billLineId", line, "quantity", "1", "restock", false)))).andExpect(status().isCreated());
    assertEquals(0, new BigDecimal("4600").compareTo(onHand(f)));
    post(a, "/api/v1/bills/" + b + "/credit-notes", Map.of("reasonCode", "WRONG_ITEM", "reason", "Wrong dish served", "refundMethod", "CASH", "lines", List.of(Map.of("billLineId", line, "quantity", "2", "restock", true)))).andExpect(status().isCreated());
    assertEquals(0, new BigDecimal("4800").compareTo(onHand(f)));
    assertEquals("PARTIALLY_REVERSED", jdbc.queryForObject("select status from stock_consumptions where bill_id=?", String.class, b));
  }

  @Test void aVariantUsesItsOwnRecipeOrInheritsTheItemsAtAPortionFactor() throws Exception {
    var f = fixture(); var a = f.a();
    var half = id(post(a, "/api/v1/menu/items/" + f.tikka() + "/variants", Map.of("name", "Half", "price", "120.00")).andExpect(status().isCreated()));
    recipe(a, "MENU_ITEM", f.tikka(), f.paneer(), "200", "g", null).andExpect(status().isOk());
    put(a, "/api/v1/inventory/recipes/VARIANT/" + half + "?outletId=" + a.outlet(), Map.of("lines", List.of(), "inheritItemRecipe", true, "portionFactor", "0.5")).andExpect(status().isOk()).andExpect(jsonPath("$.inheritItemRecipe").value(true));
    var b = bill(a, order(a, f.tikka(), "2", Map.of("variantId", half))); pay(a, b);
    assertEquals(0, new BigDecimal("4800").compareTo(onHand(f)));       // 2 x 200 x 0.5
  }

  @Test void aModifierRecipeAddsToTheDish() throws Exception {
    var f = fixture(); var a = f.a();
    var g = id(post(a, "/api/v1/modifier-groups", Map.of("outletId", a.outlet(), "name", "Extras", "minSelect", 0, "maxSelect", 2)).andExpect(status().isCreated()));
    var extra = UUID.fromString(body(post(a, "/api/v1/modifier-groups/" + g + "/modifiers", Map.of("name", "Extra paneer", "price", "30.00")).andExpect(status().isCreated()).andReturn()).get("modifiers").get(0).get("id").asText());
    put(a, "/api/v1/menu/items/" + f.tikka() + "/modifier-groups", Map.of("groupIds", List.of(g))).andExpect(status().isNoContent());
    recipe(a, "MENU_ITEM", f.tikka(), f.paneer(), "100", "g", null).andExpect(status().isOk());
    recipe(a, "MODIFIER", extra, f.paneer(), "50", "g", null).andExpect(status().isOk());
    var b = bill(a, order(a, f.tikka(), "2", Map.of("modifierIds", List.of(extra)))); pay(a, b);
    assertEquals(0, new BigDecimal("4700").compareTo(onHand(f)));       // 2 x (100 + 50)
  }

  @Test void emptyingARecipeRetiresItAndLaterSalesAreReportedAsNoRecipe() throws Exception {
    var f = fixture(); var a = f.a();
    recipe(a, "MENU_ITEM", f.tikka(), f.paneer(), "100", "g", null).andExpect(status().isOk());
    put(a, "/api/v1/inventory/recipes/MENU_ITEM/" + f.tikka() + "?outletId=" + a.outlet(), Map.of("lines", List.of())).andExpect(status().isOk()).andExpect(jsonPath("$.version").doesNotExist());
    var b = paid(a, f.tikka(), "1");
    assertEquals(0, new BigDecimal("5000").compareTo(onHand(f)));
    assertEquals("NO_RECIPE", jdbc.queryForObject("select s.reason from stock_consumption_skips s join stock_consumptions c on c.id=s.consumption_id where c.bill_id=?", String.class, b));
  }

  @Test void badRecipesAreRefusedClearly() throws Exception {
    var f = fixture(); var a = f.a();
    var url = "/api/v1/inventory/recipes/MENU_ITEM/" + f.tikka() + "?outletId=" + a.outlet();
    var l = Map.<String, Object>of("stockItemId", f.paneer(), "quantity", "10", "unit", "g");
    put(a, url, Map.of("lines", List.of(l, l))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("DUPLICATE_INGREDIENT"));
    recipe(a, "MENU_ITEM", f.tikka(), f.paneer(), "10", "ml", null).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("UNIT_FAMILY_MISMATCH"));
    recipe(a, "MENU_ITEM", f.tikka(), f.paneer(), "0", "g", null).andExpect(status().isUnprocessableEntity());
    put(a, url, Map.of("lines", List.of(l), "inheritItemRecipe", true)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("INHERIT_NOT_ALLOWED"));
    recipe(a, "COMBO", f.tikka(), f.paneer(), "10", "g", null).andExpect(status().isUnprocessableEntity());
    recipe(a, "MENU_ITEM", UUID.randomUUID(), f.paneer(), "10", "g", null).andExpect(status().isNotFound());
  }

  @Test void anotherRestaurantCannotSeeOrUseYourRecipesOrStock() throws Exception {
    var f = fixture(); var other = register();
    recipe(f.a(), "MENU_ITEM", f.tikka(), f.paneer(), "100", "g", null).andExpect(status().isOk());
    get(other, "/api/v1/inventory/recipes/MENU_ITEM/" + f.tikka() + "?outletId=" + other.outlet()).andExpect(status().isNotFound());
    get(other, "/api/v1/inventory/recipes/MENU_ITEM/" + f.tikka() + "?outletId=" + f.a().outlet()).andExpect(status().isNotFound());
    var cat = id(post(other, "/api/v1/menu/categories", Map.of("outletId", other.outlet(), "name", "X")).andExpect(status().isCreated()));
    var mine = menuItem(other, cat, "Dish", "10.00");
    recipe(other, "MENU_ITEM", mine, f.paneer(), "10", "g", null).andExpect(status().isNotFound());
    get(other, "/api/v1/inventory/recipes?outletId=" + other.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$[0].name").value("Dish"));
  }
}
