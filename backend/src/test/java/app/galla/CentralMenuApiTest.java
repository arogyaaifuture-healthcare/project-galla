package app.galla;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CentralMenuApiTest extends TenantApiBase {
  private org.springframework.test.web.servlet.ResultActions put(Acct a, String url, Object body) throws Exception {
    return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(url).header("Authorization", "Bearer " + a.token()).contentType("application/json").content(json(body)));
  }
  private org.springframework.test.web.servlet.ResultActions price(Acct a, Object item, String price) throws Exception {
    long v = jdbc.queryForObject("select version from menu_items where id = ?", Long.class, UUID.fromString(item.toString()));
    return patch(a, "/api/v1/menu/items/" + item, Map.of("basePrice", price, "version", v));
  }
  private UUID branch(Acct a) {
    return jdbc.queryForObject("insert into outlets (tenant_id, code, name, country_code, timezone, currency_code, currency_symbol, prices_include_tax, fiscal_year_start_month) "
        + "select tenant_id, 'B2', 'Branch', country_code, timezone, currency_code, currency_symbol, prices_include_tax, fiscal_year_start_month from outlets where id = ? returning id", UUID.class, a.outlet());
  }
  private Map<String, Object> pub(Acct a, UUID target, String mode) { return Map.of("sourceOutletId", a.outlet(), "targetOutletIds", List.of(target), "mode", mode); }

  @Test void publishCopiesMenuAndRespectsOutletEdits() throws Exception {
    var a = register(); var b = branch(a);
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Mains")).andExpect(status().isCreated()));
    var thali = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Thali", "basePrice", "200.00")).andExpect(status().isCreated()));
    post(a, "/api/v1/menu/items/" + thali + "/variants", Map.of("name", "Large", "price", "260.00")).andExpect(status().isCreated());

    // Preview changes nothing but tells the truth.
    post(a, "/api/v1/central-menu/preview", pub(a, b, "ADD_AND_UPDATE")).andExpect(status().isOk()).andExpect(jsonPath("$.dryRun").value(true)).andExpect(jsonPath("$.targets[0].counts.itemsCreated").value(1));
    assertEquals(0, jdbc.queryForObject("select count(*) from menu_items where outlet_id=?", Integer.class, b));

    post(a, "/api/v1/central-menu/publish", pub(a, b, "ADD_AND_UPDATE")).andExpect(status().isOk()).andExpect(jsonPath("$.dryRun").value(false)).andExpect(jsonPath("$.targets[0].counts.itemsCreated").value(1)).andExpect(jsonPath("$.targets[0].counts.categoriesCreated").value(1));
    var copy = jdbc.queryForObject("select id from menu_items where outlet_id=? and source_item_id=?", UUID.class, b, thali);
    assertEquals(1, jdbc.queryForObject("select count(*) from item_variants where menu_item_id=? and name='Large'", Integer.class, copy));
    get(a, "/api/v1/central-menu/runs").andExpect(status().isOk()).andExpect(jsonPath("$[0].mode").value("ADD_AND_UPDATE"));

    // Master price change flows to the copy.
    price(a, thali, "220.00").andExpect(status().isOk());
    post(a, "/api/v1/central-menu/publish", pub(a, b, "ADD_AND_UPDATE")).andExpect(status().isOk()).andExpect(jsonPath("$.targets[0].counts.itemsUpdated").value(1));
    assertEquals(0, new java.math.BigDecimal("220.00").compareTo(jdbc.queryForObject("select base_price from menu_items where id=?", java.math.BigDecimal.class, copy)));

    // The branch edits its own price: that field is remembered and a later publish skips it.
    price(a, copy, "250.00").andExpect(status().isOk());
    assertTrue(jdbc.queryForObject("select 'base_price' = any(overridden_fields) from menu_items where id=?", Boolean.class, copy));
    get(a, "/api/v1/central-menu/overrides?outletId=" + b).andExpect(status().isOk()).andExpect(jsonPath("$[0].fields[0]").value("base_price"));
    price(a, thali, "230.00").andExpect(status().isOk());
    post(a, "/api/v1/central-menu/publish", pub(a, b, "ADD_AND_UPDATE")).andExpect(status().isOk()).andExpect(jsonPath("$.targets[0].counts.skippedOverridden").value(1));
    assertEquals(0, new java.math.BigDecimal("250.00").compareTo(jdbc.queryForObject("select base_price from menu_items where id=?", java.math.BigDecimal.class, copy)));

    // Reset to master brings the master price back and clears the badge.
    post(a, "/api/v1/central-menu/items/" + copy + "/reset", Map.of()).andExpect(status().isOk());
    assertEquals(0, new java.math.BigDecimal("230.00").compareTo(jdbc.queryForObject("select base_price from menu_items where id=?", java.math.BigDecimal.class, copy)));
    assertEquals(0, jdbc.queryForObject("select cardinality(overridden_fields) from menu_items where id=?", Integer.class, copy));
  }

  @Test void addOnlyLeavesExistingItemsAndGuardsAreEnforced() throws Exception {
    var a = register(); var b = branch(a);
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Mains")).andExpect(status().isCreated()));
    var thali = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Thali", "basePrice", "200.00")).andExpect(status().isCreated()));
    post(a, "/api/v1/central-menu/publish", pub(a, b, "ADD_ONLY")).andExpect(status().isOk());
    price(a, thali, "300.00").andExpect(status().isOk());
    post(a, "/api/v1/central-menu/publish", pub(a, b, "ADD_ONLY")).andExpect(status().isOk()).andExpect(jsonPath("$.targets[0].counts.itemsUpdated").value(0));
    // Source cannot be its own target; a foreign outlet is 404; staff cannot publish.
    post(a, "/api/v1/central-menu/publish", pub(a, a.outlet(), "ADD_ONLY")).andExpect(status().isUnprocessableEntity());
    post(a, "/api/v1/central-menu/publish", pub(a, UUID.randomUUID(), "ADD_ONLY")).andExpect(status().isNotFound());
    post(staff(a, "MANAGER"), "/api/v1/central-menu/publish", pub(a, b, "ADD_ONLY")).andExpect(status().isForbidden());
    var other = register();
    get(other, "/api/v1/central-menu/overrides?outletId=" + b).andExpect(status().isNotFound());
  }

  @Test void barcodeIsUniquePerOutletAndShownOnThePosMenu() throws Exception {
    var a = register();
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Drinks")).andExpect(status().isCreated()));
    var x = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Cola", "basePrice", "40.00")).andExpect(status().isCreated()));
    var y = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Lime", "basePrice", "30.00")).andExpect(status().isCreated()));
    put(a, "/api/v1/menu/items/" + x + "/barcode", Map.of("barcode", "8901234")).andExpect(status().isOk()).andExpect(jsonPath("$.barcode").value("8901234"));
    put(a, "/api/v1/menu/items/" + y + "/barcode", Map.of("barcode", "8901234")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BARCODE_IN_USE"));
    put(a, "/api/v1/menu/items/" + y + "/barcode", Map.of("barcode", "ab")).andExpect(status().isUnprocessableEntity());
    get(a, "/api/v1/catalog/pos?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.items[?(@.name=='Cola')].barcode").value("8901234"));
    put(a, "/api/v1/menu/items/" + x + "/barcode", Map.of("barcode", "")).andExpect(status().isOk());
    put(a, "/api/v1/menu/items/" + y + "/barcode", Map.of("barcode", "8901234")).andExpect(status().isOk());
  }
}
