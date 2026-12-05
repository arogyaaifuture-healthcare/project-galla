package app.galla;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Ready-made menus copied into an outlet as ordinary, editable items. */
class StarterApiTest extends TenantApiBase {
  private String apply(Acct a, String key) { return "/api/v1/starter-menus/" + key + "/apply?outletId=" + a.outlet(); }
  private int count(String sql, Acct a) { return jdbc.queryForObject(sql, Integer.class, a.outlet()); }

  @Test void ownerAddsThePizzaMenuAndEditsItLikeAnyOther() throws Exception {
    var a = register();
    get(a, "/api/v1/starter-menus").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].key").value("dhaba")).andExpect(jsonPath("$[1].items").value(23));
    post(a, apply(a, "pizza"), Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.categoriesCreated").value(5)).andExpect(jsonPath("$.itemsCreated").value(23)).andExpect(jsonPath("$.itemsSkipped").value(0));
    assertEquals(5, count("select count(*) from menu_categories where outlet_id=?", a));
    assertEquals(23, count("select count(*) from menu_items where outlet_id=? and active", a));
    assertEquals(17 * 3, count("select count(*) from item_variants v join menu_items i on i.id=v.menu_item_id where i.outlet_id=?", a), "17 pizzas and toppings come in three sizes");
    assertEquals(0, count("select count(*) from menu_items where outlet_id=? and food_type <> 'VEG'", a), "the pizza menu is all vegetarian");
    assertEquals(0, count("select count(*) from menu_items where outlet_id=? and name ilike '%chicken%'", a), "a pizza shop sees no restaurant dishes");
    var m = jdbc.queryForMap("select base_price, description from menu_items where outlet_id=? and name='Margherita'", a.outlet());
    assertEquals(0, ((java.math.BigDecimal) m.get("base_price")).compareTo(new java.math.BigDecimal("89")), "the base price is the smallest size");
    assertEquals("Single cheese topping", m.get("description"));
    assertEquals("Large:239.00", jdbc.queryForObject("select v.name || ':' || v.price from item_variants v join menu_items i on i.id=v.menu_item_id where i.outlet_id=? and i.name='Margherita' order by v.sort_order desc limit 1", String.class, a.outlet()));

    // the owner can reprice and rename it with the normal menu calls
    var id = jdbc.queryForObject("select id from menu_items where outlet_id=? and name='Margherita'", UUID.class, a.outlet());
    var v = jdbc.queryForObject("select version from menu_items where id=?", Long.class, id);
    patch(a, "/api/v1/menu/items/" + id, Map.of("name", "Margherita Special", "basePrice", "95", "version", v)).andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Margherita Special")).andExpect(jsonPath("$.basePrice").value("95.00"));
    assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='STARTER_MENU_APPLIED'", Integer.class, a.tenant()));
  }

  @Test void addingAgainOrOnTopOfAnExistingMenuNeverChangesWhatIsThere() throws Exception {
    var a = register();
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "classic range")).andExpect(status().isCreated()));
    post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "MARGHERITA", "basePrice", "1")).andExpect(status().isCreated());
    post(a, apply(a, "pizza"), Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.categoriesCreated").value(4)).andExpect(jsonPath("$.itemsCreated").value(22)).andExpect(jsonPath("$.itemsSkipped").value(1));
    assertEquals(0, jdbc.queryForObject("select base_price from menu_items where outlet_id=? and name='MARGHERITA'", java.math.BigDecimal.class, a.outlet()).compareTo(java.math.BigDecimal.ONE), "an existing item keeps its price");
    assertEquals(0, count("select count(*) from item_variants v join menu_items i on i.id=v.menu_item_id where i.outlet_id=? and i.name='MARGHERITA'", a));
    post(a, apply(a, "pizza"), Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.itemsCreated").value(0)).andExpect(jsonPath("$.itemsSkipped").value(23));
    assertEquals(23, count("select count(*) from menu_items where outlet_id=? and active", a));
  }

  @Test void theRestaurantMenuLoadsAndOnlyOwnerOrManagerFromTheRightRestaurantCanAddOne() throws Exception {
    var a = register();
    post(a, apply(a, "dhaba"), Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.categoriesCreated").value(10)).andExpect(jsonPath("$.itemsCreated").value(116));
    assertEquals(0, count("select count(*) from menu_items where outlet_id=? and name ilike '%pizza%'", a));
    assertTrue(count("select count(*) from menu_items where outlet_id=? and food_type='NON_VEG'", a) > 0);
    post(a, apply(a, "sushi"), Map.of()).andExpect(status().isNotFound());
    var other = register();
    post(other, "/api/v1/starter-menus/pizza/apply?outletId=" + a.outlet(), Map.of()).andExpect(status().isNotFound());
    var cashier = staff(a, "CASHIER");
    post(cashier, apply(a, "pizza"), Map.of()).andExpect(status().isForbidden());
    get(cashier, "/api/v1/starter-menus").andExpect(status().isForbidden());
    post(staff(a, "MANAGER"), apply(a, "pizza"), Map.of()).andExpect(status().isOk());
  }
}
