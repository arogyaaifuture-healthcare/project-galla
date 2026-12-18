package app.galla;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** H5: packaging charge, open items, combos. Thali 200.00 + 5% tax; Lassi 100.00 untaxed. */
class PackagingOpenComboApiTest extends TenantApiBase {
  org.springframework.test.web.servlet.ResultActions put(Acct a, String url, Object body) throws Exception {
    return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(url).header("Authorization", "Bearer " + a.token()).contentType("application/json").content(json(body)));
  }
  org.springframework.test.web.servlet.ResultActions delete(Acct a, String url) throws Exception {
    return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(url).header("Authorization", "Bearer " + a.token()));
  }
  record Fx(Acct a, UUID thali, UUID lassi, UUID cat) {}

  Fx fixture() throws Exception {
    var a = register();
    var tax = id(post(a, "/api/v1/tax-profiles", Map.of("name", "T5", "components", List.of(Map.of("name", "CGST", "ratePercent", "2.5"), Map.of("name", "SGST", "ratePercent", "2.5")))).andExpect(status().isCreated()));
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Mains")).andExpect(status().isCreated()));
    var thali = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Thali", "basePrice", "200.00")).andExpect(status().isCreated()));
    var lassi = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Lassi", "basePrice", "100.00")).andExpect(status().isCreated()));
    jdbc.update("update menu_items set tax_profile_id=? where id=?", tax, thali);
    jdbc.update("update outlets set prices_include_tax=false, round_off_mode='NONE', service_charge_percent=0, open_items_enabled=false, open_item_max_price=500 where id=?", a.outlet());
    return new Fx(a, thali, lassi, cat);
  }
  UUID order(Fx f, String type) throws Exception { return id(post(f.a(), "/api/v1/orders", Map.of("outletId", f.a().outlet(), "orderType", type)).andExpect(status().isCreated())); }
  void addItem(Fx f, UUID o, UUID item, String qty) throws Exception { post(f.a(), "/api/v1/orders/" + o + "/items", Map.of("menuItemId", item, "quantity", qty)).andExpect(status().isCreated()); }
  com.fasterxml.jackson.databind.JsonNode bill(Fx f, UUID o) throws Exception { return body(post(f.a(), "/api/v1/orders/" + o + "/bills", Map.of()).andExpect(status().isCreated()).andReturn()); }
  BigDecimal sql(String q, Object... args) { return jdbc.queryForObject(q, BigDecimal.class, args); }

  @Test void perItemPackagingIsAddedForTheChosenOrderTypesOnly() throws Exception {
    var f = fixture(); var a = f.a();
    jdbc.update("update menu_items set packaging_charge=10 where id=?", f.thali());
    put(a, "/api/v1/menu/items/" + f.lassi() + "/packaging", Map.of("packagingCharge", "5.50")).andExpect(status().isOk()).andExpect(jsonPath("$.packagingCharge").value("5.50"));
    jdbc.update("update outlets set packaging_mode='PER_ITEM', packaging_order_types=ARRAY['TAKEAWAY'] where id=?", a.outlet());
    var o = order(f, "TAKEAWAY"); addItem(f, o, f.thali(), "2"); addItem(f, o, f.lassi(), "1");
    var b = bill(f, o);       // 2 x 10 + 1 x 5.50 = 25.50, untaxed (no packaging tax profile); 400 + 20 tax + 100 + 25.50
    assertEquals(0, new BigDecimal("545.50").compareTo(new BigDecimal(b.get("grandTotal").asText())));
    assertEquals(0, new BigDecimal("25.50").compareTo(sql("select packaging_charge_total from bills where id=?::uuid", b.get("id").asText())));
    assertEquals(1, jdbc.queryForObject("select count(*) from bill_lines where bill_id=?::uuid and line_type='PACKAGING_CHARGE'", Integer.class, b.get("id").asText()));
    jdbc.update("update outlets set packaging_order_types=ARRAY['DELIVERY'] where id=?", a.outlet());
    var o2 = order(f, "TAKEAWAY"); addItem(f, o2, f.thali(), "1");
    assertEquals(0, new BigDecimal("210.00").compareTo(new BigDecimal(bill(f, o2).get("grandTotal").asText())));
  }

  @Test void flatPackagingIsChargedOncePerOrderEvenAfterAVoid() throws Exception {
    var f = fixture(); var a = f.a();
    jdbc.update("update outlets set packaging_mode='FLAT_PER_ORDER', packaging_flat_charge=15, packaging_order_types=ARRAY['TAKEAWAY'] where id=?", a.outlet());
    var o = order(f, "TAKEAWAY"); addItem(f, o, f.lassi(), "1");
    var b1 = bill(f, o);
    assertEquals(0, new BigDecimal("115.00").compareTo(new BigDecimal(b1.get("grandTotal").asText())));
    post(a, "/api/v1/bills/" + b1.get("id").asText() + "/void", Map.of("reason", "Entered by mistake")).andExpect(status().isOk());
    var b2 = bill(f, o);      // the first bill is void, so the charge comes back on the new one
    assertEquals(0, new BigDecimal("115.00").compareTo(new BigDecimal(b2.get("grandTotal").asText())));
    assertEquals(1, jdbc.queryForObject("select count(*) from bills where order_id=? and packaging_kind='FLAT' and status<>'VOID'", Integer.class, o));
  }

  @Test void openItemsAreSwitchedAndLimitedPerOutletAndRole() throws Exception {
    var f = fixture(); var a = f.a(); var o = order(f, "TAKEAWAY");
    var item = Map.of("name", "Special lassi", "price", "120.00", "quantity", "2");
    post(a, "/api/v1/orders/" + o + "/open-items", item).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OPEN_ITEMS_OFF"));
    jdbc.update("update outlets set open_items_enabled=true where id=?", a.outlet());
    var cashier = staff(a, "CASHIER");
    post(cashier, "/api/v1/orders/" + o + "/open-items", item).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("OPEN_ITEM_NOT_ALLOWED"));
    post(a, "/api/v1/orders/" + o + "/open-items", Map.of("name", "Big", "price", "900.00")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("OPEN_ITEM_PRICE_TOO_HIGH"));
    post(a, "/api/v1/orders/" + o + "/open-items", Map.of("name", "Free", "price", "0")).andExpect(status().isUnprocessableEntity());
    post(a, "/api/v1/orders/" + o + "/open-items", Map.of("name", "X", "price", "10", "taxProfileId", UUID.randomUUID())).andExpect(status().isNotFound());
    post(a, "/api/v1/orders/" + o + "/open-items", item).andExpect(status().isCreated()).andExpect(jsonPath("$.items[0].openItem").value(true)).andExpect(jsonPath("$.items[0].lineTotal").value("240.00"));
    var line = jdbc.queryForObject("select id from order_items where order_id=? and is_open_item", UUID.class, o);
    assertEquals("OPEN_ITEM", jdbc.queryForObject("select price_source from order_items where id=?", String.class, line));
    assertEquals(0, new BigDecimal("240.00").compareTo(new BigDecimal(bill(f, o).get("grandTotal").asText())));
    post(cashier, "/api/v1/orders/" + o + "/items/" + line + "/save-as-menu-item", Map.of("categoryId", f.cat())).andExpect(status().isForbidden());
    post(a, "/api/v1/orders/" + o + "/items/" + line + "/save-as-menu-item", Map.of("categoryId", f.cat())).andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Special lassi")).andExpect(jsonPath("$.price").value("120.00"));
    assertEquals(1, jdbc.queryForObject("select count(*) from menu_items where outlet_id=? and name='Special lassi'", Integer.class, a.outlet()));
    put(a, "/api/v1/outlets/" + a.outlet() + "/role-permissions", Map.of("permissions", List.of(Map.of("role", "CASHIER", "permission", "OPEN_ITEM", "allowed", true)))).andExpect(status().isOk());
    var o2 = order(f, "TAKEAWAY");
    post(cashier, "/api/v1/orders/" + o2 + "/open-items", item).andExpect(status().isCreated());
  }

  @Test void aComboIsOneChoiceSplitOverItsPartsExactly() throws Exception {
    var f = fixture(); var a = f.a();
    var meal = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", f.cat(), "name", "Meal", "basePrice", "270.00")).andExpect(status().isCreated()));
    var o0 = order(f, "TAKEAWAY");
    jdbc.update("update menu_items set item_kind='COMBO' where id=?", meal);
    post(a, "/api/v1/orders/" + o0 + "/items", Map.of("menuItemId", meal, "quantity", "1")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("COMBO_EMPTY"));
    jdbc.update("update menu_items set item_kind='STANDARD' where id=?", meal);
    put(a, "/api/v1/menu/items/" + meal + "/combo", Map.of("parts", List.of(Map.of("itemId", f.thali(), "quantity", "1"), Map.of("itemId", f.lassi(), "quantity", "1")))).andExpect(status().isOk())
        .andExpect(jsonPath("$.combo").value(true)).andExpect(jsonPath("$.partsListTotal").value("300.00")).andExpect(jsonPath("$.parts.length()").value(2));
    var other = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", f.cat(), "name", "Mega", "basePrice", "999.00")).andExpect(status().isCreated()));
    put(a, "/api/v1/menu/items/" + other + "/combo", Map.of("parts", List.of(Map.of("itemId", meal, "quantity", "1")))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("COMBO_NESTING_NOT_ALLOWED"));
    put(a, "/api/v1/menu/items/" + f.thali() + "/combo", Map.of("parts", List.of(Map.of("itemId", f.lassi(), "quantity", "1")))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("COMBO_NESTING_NOT_ALLOWED"));

    var o = order(f, "TAKEAWAY");
    var d = body(post(a, "/api/v1/orders/" + o + "/items", Map.of("menuItemId", meal, "quantity", "2")).andExpect(status().isCreated()).andReturn());
    assertEquals(3, d.get("items").size());
    assertEquals("540.00", d.get("order").get("subtotal").asText());      // 2 x 270, split 360.00 / 180.00 over the parts
    assertEquals(0, new BigDecimal("360.00").compareTo(sql("select fixed_line_amount from order_items where order_id=? and name_snapshot like 'Thali%'", o)));
    assertEquals(0, new BigDecimal("180.00").compareTo(sql("select fixed_line_amount from order_items where order_id=? and name_snapshot like 'Lassi%'", o)));
    var header = jdbc.queryForObject("select id from order_items where order_id=? and combo_role='HEADER'", UUID.class, o);
    var part = jdbc.queryForObject("select id from order_items where order_id=? and combo_role='COMPONENT' limit 1", UUID.class, o);
    patch(a, "/api/v1/orders/" + o + "/items/" + part, Map.of("quantity", "3")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COMBO_PART_LOCKED"));
    patch(a, "/api/v1/orders/" + o + "/items/" + header, Map.of("quantity", "3")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COMBO_QTY_FIXED"));
    delete(a, "/api/v1/orders/" + o + "/items/" + part).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COMBO_PART_LOCKED"));
    delete(a, "/api/v1/orders/" + o + "/items/" + header).andExpect(status().isOk());
    assertEquals(0, jdbc.queryForObject("select count(*) from order_items where order_id=?", Integer.class, o));

    post(a, "/api/v1/orders/" + o + "/items", Map.of("menuItemId", meal, "quantity", "2")).andExpect(status().isCreated());
    post(a, "/api/v1/orders/" + o + "/kots", Map.of()).andExpect(status().isCreated());
    assertEquals(0, jdbc.queryForObject("select count(*) from order_items where order_id=? and kot_id is null", Integer.class, o));       // the header travels with its parts
    var b = bill(f, o);       // Thali part 360 + 18 tax, Lassi part 180
    assertEquals(0, new BigDecimal("558.00").compareTo(new BigDecimal(b.get("grandTotal").asText())));
    assertEquals(2, jdbc.queryForObject("select count(*) from bill_lines where bill_id=?::uuid and line_type='ITEM'", Integer.class, b.get("id").asText()));
    post(a, "/api/v1/orders/" + o + "/items/" + header(o) + "/cancel", Map.of("reason", "Guest left")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ITEM_BILLED"));
  }
  UUID header(UUID o) { return jdbc.queryForObject("select id from order_items where order_id=? and combo_role='HEADER' and status='ACTIVE'", UUID.class, o); }
}
