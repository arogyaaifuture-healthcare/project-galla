package app.galla;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

class CatalogApiTest extends TenantApiBase {
  UUID tax(Acct a) throws Exception { return id(post(a, "/api/v1/tax-profiles", Map.of("name", "GST 5", "components", List.of(Map.of("name", "CGST", "ratePercent", "2.5"), Map.of("name", "SGST", "ratePercent", "2.5")))).andExpect(status().isCreated())); }
  UUID station(Acct a, String n) throws Exception { return id(post(a, "/api/v1/stations", Map.of("outletId", a.outlet(), "name", n)).andExpect(status().isCreated())); }
  UUID category(Acct a) throws Exception { return id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Mains")).andExpect(status().isCreated())); }
  UUID item(Acct a, UUID c, String n) throws Exception { return id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", c, "name", n, "basePrice", "100")).andExpect(status().isCreated())); }
  org.springframework.test.web.servlet.ResultActions put(Acct a, String url, Object body) throws Exception {
    return mvc.perform(MockMvcRequestBuilders.put(url).header("Authorization", "Bearer " + a.token()).contentType("application/json").content(json(body)));
  }

  @Test void assignTaxAndStationAndRejectForeignOnes() throws Exception {
    var a = register(); var other = register(); var i = item(a, category(a), "Naan"); var t = tax(a); var s = station(a, "Tandoor");
    put(a, "/api/v1/menu/items/" + i + "/assignment", Map.of("taxProfileId", t, "stationId", s)).andExpect(status().isOk()).andExpect(jsonPath("$.taxProfileId").value(t.toString()));
    assertEquals(t, jdbc.queryForObject("select tax_profile_id from menu_items where id=?", UUID.class, i));
    put(a, "/api/v1/menu/items/" + i + "/assignment", Map.of("taxProfileId", tax(other))).andExpect(status().isNotFound());
    put(a, "/api/v1/menu/items/" + i + "/assignment", Map.of("stationId", UUID.randomUUID())).andExpect(status().isNotFound());
    put(a, "/api/v1/menu/items/" + i + "/assignment", Map.of()).andExpect(status().isOk());
    assertNull(jdbc.queryForObject("select tax_profile_id from menu_items where id=?", UUID.class, i));
    put(other, "/api/v1/menu/items/" + i + "/assignment", Map.of()).andExpect(status().isNotFound());
    put(staff(a, "CASHIER"), "/api/v1/menu/items/" + i + "/assignment", Map.of()).andExpect(status().isForbidden());
  }
  @Test void variantsLifecycle() throws Exception {
    var a = register(); var i = item(a, category(a), "Biryani");
    var v = id(post(a, "/api/v1/menu/items/" + i + "/variants", Map.of("name", "Half", "price", "150")).andExpect(status().isCreated()).andExpect(jsonPath("$.price").value("150.00")));
    post(a, "/api/v1/menu/items/" + i + "/variants", Map.of("name", "Full", "price", "250.5")).andExpect(status().isCreated());
    post(a, "/api/v1/menu/items/" + i + "/variants", Map.of("name", "Bad", "price", "1.234")).andExpect(status().isUnprocessableEntity());
    patch(a, "/api/v1/menu/variants/" + v, Map.of("price", "160", "active", false)).andExpect(jsonPath("$.price").value("160.00")).andExpect(jsonPath("$.active").value(false));
    get(a, "/api/v1/menu/items/" + i + "/variants").andExpect(jsonPath("$", hasSize(2)));
    get(register(), "/api/v1/menu/items/" + i + "/variants").andExpect(status().isNotFound());
  }
  @Test void modifierGroupsAndAttachingToItems() throws Exception {
    var a = register(); var i = item(a, category(a), "Pizza");
    post(a, "/api/v1/modifier-groups", Map.of("outletId", a.outlet(), "name", "Toppings", "minSelect", 3, "maxSelect", 2)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("GROUP_LIMITS"));
    var g = id(post(a, "/api/v1/modifier-groups", Map.of("outletId", a.outlet(), "name", "Toppings", "minSelect", 0, "maxSelect", 3)).andExpect(status().isCreated()));
    post(a, "/api/v1/modifier-groups/" + g + "/modifiers", Map.of("name", "Cheese", "price", "30")).andExpect(status().isCreated()).andExpect(jsonPath("$.modifiers", hasSize(1)));
    var res = post(a, "/api/v1/modifier-groups/" + g + "/modifiers", Map.of("name", "Olives")).andExpect(status().isCreated()).andExpect(jsonPath("$.modifiers", hasSize(2)));
    var mod = body(res.andReturn()).at("/modifiers/0/id").asText();
    patch(a, "/api/v1/modifiers/" + mod, Map.of("price", "35")).andExpect(status().isOk());
    patch(a, "/api/v1/modifier-groups/" + g, Map.of("minSelect", 5)).andExpect(status().isUnprocessableEntity());
    put(a, "/api/v1/menu/items/" + i + "/modifier-groups", Map.of("groupIds", List.of(g))).andExpect(status().isNoContent());
    put(a, "/api/v1/menu/items/" + i + "/modifier-groups", Map.of("groupIds", List.of(UUID.randomUUID()))).andExpect(status().isNotFound());
    get(a, "/api/v1/modifier-groups?outletId=" + a.outlet()).andExpect(jsonPath("$", hasSize(1)));
    // the attached group is what the order screen and the order validation use
    var o = id(post(a, "/api/v1/orders", Map.of("outletId", a.outlet(), "orderType", "TAKEAWAY")).andExpect(status().isCreated()));
    post(a, "/api/v1/orders/" + o + "/items", Map.of("menuItemId", i, "quantity", "1", "modifierIds", List.of(UUID.fromString(mod)))).andExpect(status().isCreated()).andExpect(jsonPath("$.items[0].unitPrice").value("135.00"));
  }
  @Test void aDishDescriptionIsSavedAndTooLongOnesAreRefused() throws Exception {
    var a = register(); var c = category(a);
    post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", c, "name", "White Sauce Pasta", "basePrice", "220", "description", "Penne in creamy white sauce with mushrooms")).andExpect(status().isCreated());
    post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", c, "name", "Dal", "basePrice", "150")).andExpect(status().isCreated());
    post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", c, "name", "Long", "basePrice", "10", "description", "x".repeat(301))).andExpect(status().isUnprocessableEntity());
    var items = body(get(a, "/api/v1/catalog/pos?outletId=" + a.outlet()).andExpect(status().isOk()).andReturn()).path("items");
    var byName = new java.util.HashMap<String, String>();
    for (var n : items) byName.put(n.path("name").asText(), n.path("description").isNull() ? null : n.path("description").asText());
    assertEquals("Penne in creamy white sauce with mushrooms", byName.get("White Sauce Pasta"));
    assertNull(byName.get("Dal"));
  }
  @Test void posSnapshotHasEtagAndAnswers304() throws Exception {
    var a = register(); var c = category(a); var i = item(a, c, "Naan"); var t = tax(a); var s = station(a, "Tandoor");
    put(a, "/api/v1/menu/items/" + i + "/assignment", Map.of("taxProfileId", t, "stationId", s)).andExpect(status().isOk());
    var r = get(a, "/api/v1/catalog/pos?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(header().exists("ETag")).andExpect(jsonPath("$.items[0].taxProfileId").value(t.toString()))
        .andExpect(jsonPath("$.categories", hasSize(1))).andReturn();
    var etag = r.getResponse().getHeader("ETag");
    mvc.perform(MockMvcRequestBuilders.get("/api/v1/catalog/pos?outletId=" + a.outlet()).header("Authorization", "Bearer " + a.token()).header("If-None-Match", etag)).andExpect(status().isNotModified());
    patch(a, "/api/v1/menu/items/" + i, Map.of("basePrice", "120", "version", jdbc.queryForObject("select version from menu_items where id=?", Long.class, i))).andExpect(status().isOk());     // any change gives a new tag
    var r2 = get(a, "/api/v1/catalog/pos?outletId=" + a.outlet()).andReturn();
    assertNotEquals(etag, r2.getResponse().getHeader("ETag"));
    mvc.perform(MockMvcRequestBuilders.get("/api/v1/catalog/pos?outletId=" + a.outlet()).header("Authorization", "Bearer " + a.token()).header("If-None-Match", etag)).andExpect(status().isOk());
    get(register(), "/api/v1/catalog/pos?outletId=" + a.outlet()).andExpect(status().isNotFound());
  }
  String imp(Acct a, String csv, boolean dry) throws Exception {
    return post(a, "/api/v1/menu/import?outletId=" + a.outlet(), Map.of("csv", csv, "dryRun", dry)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  }
  @Test void csvImportIsAllOrNothingWithRowErrors() throws Exception {
    var a = register(); tax(a); station(a, "Tandoor");
    var good = "Category,Name,Price,Food Type,Short Code,Tax Profile,Station\nStarters,\"Paneer, Tikka\",220,veg,PT1,GST 5,Tandoor\nStarters,Soup,90.50,,,,\nDrinks,Lassi,60,VEG,L1,,\n";
    assertTrue(imp(a, good, true).contains("\"created\":0"));
    assertEquals(0, jdbc.queryForObject("select count(*) from menu_items where tenant_id=?", Integer.class, a.tenant()));      // dry run stores nothing
    assertTrue(imp(a, good, false).contains("\"created\":3"));
    assertEquals(3, jdbc.queryForObject("select count(*) from menu_items where tenant_id=?", Integer.class, a.tenant()));
    assertEquals(2, jdbc.queryForObject("select count(*) from menu_categories where tenant_id=?", Integer.class, a.tenant()));
    assertEquals("Paneer, Tikka", jdbc.queryForObject("select name from menu_items where short_code='PT1' and tenant_id=?", String.class, a.tenant()));
    assertNotNull(jdbc.queryForObject("select tax_profile_id from menu_items where short_code='PT1' and tenant_id=?", UUID.class, a.tenant()));
    var bad = imp(a, "category,name,price,food_type\nMains,Dal,abc,\nMains,Dal2,50,JUNK\nStarters,Soup,10,\nMains,Rice,40,\nMains,Rice,40,\n", false);
    assertTrue(bad.contains("\"created\":0")); assertTrue(bad.contains("Price must be")); assertTrue(bad.contains("food_type must be")); assertTrue(bad.contains("already exists")); assertTrue(bad.contains("appears twice"));
    assertEquals(3, jdbc.queryForObject("select count(*) from menu_items where tenant_id=?", Integer.class, a.tenant()));      // one bad row created nothing
    post(a, "/api/v1/menu/import?outletId=" + a.outlet(), Map.of("csv", "name,price\nX,1\n", "dryRun", false)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("CSV_HEADER"));
    post(a, "/api/v1/menu/import?outletId=" + a.outlet(), Map.of("csv", "category,name,price\n\"open,1\n", "dryRun", false)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("CSV_INVALID"));
    post(a, "/api/v1/menu/import?outletId=" + a.outlet(), Map.of("csv", "category,name,price\nA,B,1,tax\nC,D,2,x\n", "dryRun", true)).andExpect(status().isOk());
    post(staff(a, "CASHIER"), "/api/v1/menu/import?outletId=" + a.outlet(), Map.of("csv", good, "dryRun", false)).andExpect(status().isForbidden());
    post(register(), "/api/v1/menu/import?outletId=" + a.outlet(), Map.of("csv", good, "dryRun", false)).andExpect(status().isNotFound());
  }
}
