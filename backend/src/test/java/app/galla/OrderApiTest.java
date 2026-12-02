package app.galla;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import app.galla.override.OverrideService;

class OrderApiTest extends TenantApiBase {
  @Autowired OverrideService override;

  record Fx(Acct a, UUID table, UUID table2, UUID tandoor, UUID wok, UUID naan, UUID curry, UUID noodles) {}

  Fx fixture() throws Exception {
    var a = register();
    var area = id(post(a, "/api/v1/floor/areas", Map.of("outletId", a.outlet(), "name", "Hall")).andExpect(status().isCreated()));
    var t1 = id(post(a, "/api/v1/floor/tables", Map.of("outletId", a.outlet(), "areaId", area, "name", "T1")).andExpect(status().isCreated()));
    var t2 = id(post(a, "/api/v1/floor/tables", Map.of("outletId", a.outlet(), "areaId", area, "name", "T2")).andExpect(status().isCreated()));
    var tandoor = id(post(a, "/api/v1/stations", Map.of("outletId", a.outlet(), "name", "Tandoor")).andExpect(status().isCreated()));
    var wok = id(post(a, "/api/v1/stations", Map.of("outletId", a.outlet(), "name", "Wok")).andExpect(status().isCreated()));
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Mains")).andExpect(status().isCreated()));
    UUID naan = item(a, cat, "Butter Naan", "40.00", tandoor), curry = item(a, cat, "Paneer Curry", "220.00", wok), noodles = item(a, cat, "Noodles", "150.00", wok);
    return new Fx(a, t1, t2, tandoor, wok, naan, curry, noodles);
  }
  UUID item(Acct a, UUID cat, String name, String price, UUID station) throws Exception {
    var id = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", name, "basePrice", price)).andExpect(status().isCreated()));
    jdbc.update("update menu_items set station_id=? where id=?", station, id);
    return id;
  }
  UUID dineIn(Fx f, UUID table) throws Exception {
    return id(post(f.a(), "/api/v1/orders", Map.of("outletId", f.a().outlet(), "orderType", "DINE_IN", "tableId", table, "guestCount", 2)).andExpect(status().isCreated()));
  }
  void add(Fx f, UUID order, UUID item, String qty) throws Exception { post(f.a(), "/api/v1/orders/" + order + "/items", Map.of("menuItemId", item, "quantity", qty)).andExpect(status().isCreated()); }

  @Test void createOrderNumbersTableAndOccupancy() throws Exception {
    var f = fixture();
    var o = dineIn(f, f.table());
    get(f.a(), "/api/v1/orders/" + o).andExpect(jsonPath("$.order.orderNo").value(1)).andExpect(jsonPath("$.order.status").value("OPEN")).andExpect(jsonPath("$.order.tableName").value("T1"));
    get(f.a(), "/api/v1/floor/tables?outletId=" + f.a().outlet()).andExpect(jsonPath("$[0].status").value("OCCUPIED")).andExpect(jsonPath("$[0].orderId").value(o.toString()));
    post(f.a(), "/api/v1/orders", Map.of("outletId", f.a().outlet(), "orderType", "DINE_IN", "tableId", f.table())).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TABLE_OCCUPIED"));
    post(f.a(), "/api/v1/orders", Map.of("outletId", f.a().outlet(), "orderType", "DINE_IN")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("TABLE_REQUIRED"));
    post(f.a(), "/api/v1/orders", Map.of("outletId", f.a().outlet(), "orderType", "TAKEAWAY", "tableId", f.table2())).andExpect(status().isUnprocessableEntity());
    var take = id(post(f.a(), "/api/v1/orders", Map.of("outletId", f.a().outlet(), "orderType", "TAKEAWAY")).andExpect(status().isCreated()).andExpect(jsonPath("$.order.orderNo").value(2)));
    assertNotNull(take);
  }
  @Test void itemsGetPriceSnapshotsAndRunningTotal() throws Exception {
    var f = fixture(); var o = dineIn(f, f.table());
    add(f, o, f.naan(), "2"); add(f, o, f.curry(), "1.5");
    get(f.a(), "/api/v1/orders/" + o).andExpect(jsonPath("$.items", hasSize(2))).andExpect(jsonPath("$.order.subtotal").value("410.00")).andExpect(jsonPath("$.items[0].unitPrice").value("40.00"))
        .andExpect(jsonPath("$.items[1].lineTotal").value("330.00")).andExpect(jsonPath("$.order.itemCount").value(2));
    jdbc.update("update menu_items set base_price=999 where id=?", f.naan());   // later price change must not touch the order
    get(f.a(), "/api/v1/orders/" + o).andExpect(jsonPath("$.order.subtotal").value("410.00"));
    post(f.a(), "/api/v1/orders/" + o + "/items", Map.of("menuItemId", f.naan(), "quantity", "0")).andExpect(status().isUnprocessableEntity());
    post(f.a(), "/api/v1/orders/" + o + "/items", Map.of("menuItemId", f.naan(), "quantity", "1.2345")).andExpect(status().isUnprocessableEntity());
    jdbc.update("update menu_items set available=false where id=?", f.curry());
    post(f.a(), "/api/v1/orders/" + o + "/items", Map.of("menuItemId", f.curry(), "quantity", "1")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ITEM_UNAVAILABLE"));
  }
  @Test void variantsAndModifiersAreValidatedAndPriced() throws Exception {
    var f = fixture(); var o = dineIn(f, f.table());
    var half = UUID.randomUUID(); var full = UUID.randomUUID();
    jdbc.update("insert into item_variants(id,tenant_id,menu_item_id,name,price) values (?,?,?,?,?),(?,?,?,?,?)", half, f.a().tenant(), f.curry(), "Half", 130, full, f.a().tenant(), f.curry(), "Full", 220);
    post(f.a(), "/api/v1/orders/" + o + "/items", Map.of("menuItemId", f.curry(), "quantity", "1")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("VARIANT_REQUIRED"));
    var grp = UUID.randomUUID(); var cheese = UUID.randomUUID(); var spicy = UUID.randomUUID();
    jdbc.update("insert into modifier_groups(id,tenant_id,outlet_id,name,min_select,max_select) values (?,?,?,?,1,1)", grp, f.a().tenant(), f.a().outlet(), "Extras");
    jdbc.update("insert into modifiers(id,tenant_id,group_id,name,price) values (?,?,?,?,25),(?,?,?,?,0)", cheese, f.a().tenant(), grp, "Extra cheese", spicy, f.a().tenant(), grp, "Spicy");
    jdbc.update("insert into item_modifier_groups(menu_item_id,group_id) values (?,?)", f.curry(), grp);
    post(f.a(), "/api/v1/orders/" + o + "/items", Map.of("menuItemId", f.curry(), "variantId", half, "quantity", "1")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("MODIFIER_MIN"));
    post(f.a(), "/api/v1/orders/" + o + "/items", Map.of("menuItemId", f.curry(), "variantId", half, "quantity", "1", "modifierIds", List.of(cheese, spicy))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("MODIFIER_MAX"));
    post(f.a(), "/api/v1/orders/" + o + "/items", Map.of("menuItemId", f.curry(), "variantId", half, "quantity", "2", "modifierIds", List.of(cheese))).andExpect(status().isCreated())
        .andExpect(jsonPath("$.items[0].name").value("Paneer Curry (Half)")).andExpect(jsonPath("$.items[0].unitPrice").value("155.00")).andExpect(jsonPath("$.items[0].modifiers[0].name").value("Extra cheese"))
        .andExpect(jsonPath("$.order.subtotal").value("310.00"));
    post(f.a(), "/api/v1/orders/" + o + "/items", Map.of("menuItemId", f.naan(), "quantity", "1", "modifierIds", List.of(cheese))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("MODIFIER_INVALID"));
  }
  @Test void kotSplitsByStationAndLocksLines() throws Exception {
    var f = fixture(); var o = dineIn(f, f.table());
    post(f.a(), "/api/v1/orders/" + o + "/kots", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NO_DRAFT_ITEMS"));
    add(f, o, f.naan(), "2"); add(f, o, f.curry(), "1"); add(f, o, f.noodles(), "1");
    post(f.a(), "/api/v1/orders/" + o + "/kots", Map.of()).andExpect(status().isCreated()).andExpect(jsonPath("$.kots", hasSize(2))).andExpect(jsonPath("$.kots[0].kotNo").value(1))
        .andExpect(jsonPath("$.kots[1].kotNo").value(2)).andExpect(jsonPath("$.kots[1].itemIds", hasSize(2))).andExpect(jsonPath("$.items[0].kotNo").value(1));
    var line = body(get(f.a(), "/api/v1/orders/" + o).andReturn()).at("/items/0/id").asText();
    patch(f.a(), "/api/v1/orders/" + o + "/items/" + line, Map.of("quantity", "5")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ITEM_LOCKED"));
    mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/v1/orders/" + o + "/items/" + line).header("Authorization", "Bearer " + f.a().token())).andExpect(status().isConflict());
    add(f, o, f.naan(), "1");
    post(f.a(), "/api/v1/orders/" + o + "/kots", Map.of()).andExpect(status().isCreated()).andExpect(jsonPath("$.kots", hasSize(3))).andExpect(jsonPath("$.kots[2].kotNo").value(3));
    post(f.a(), "/api/v1/orders/" + o + "/kots", Map.of()).andExpect(status().isConflict());
  }
  @Test void draftLinesCanBeEditedAndRemoved() throws Exception {
    var f = fixture(); var o = dineIn(f, f.table()); add(f, o, f.naan(), "1");
    var line = body(get(f.a(), "/api/v1/orders/" + o).andReturn()).at("/items/0/id").asText();
    patch(f.a(), "/api/v1/orders/" + o + "/items/" + line, Map.of("quantity", "3", "notes", "less oil")).andExpect(status().isOk()).andExpect(jsonPath("$.items[0].quantity").value("3")).andExpect(jsonPath("$.items[0].notes").value("less oil"));
    mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/v1/orders/" + o + "/items/" + line).header("Authorization", "Bearer " + f.a().token())).andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(0)));
  }
  @Test void cancellingASentLineNeedsManagerApproval() throws Exception {
    var f = fixture(); var o = dineIn(f, f.table());
    override.setPin(f.a().tenant(), f.a().user(), "4821");
    var cashier = staff(f.a(), "CASHIER");
    add(f, o, f.naan(), "1");
    post(f.a(), "/api/v1/orders/" + o + "/kots", Map.of());
    var line = body(get(f.a(), "/api/v1/orders/" + o).andReturn()).at("/items/0/id").asText();
    post(cashier, "/api/v1/orders/" + o + "/items/" + line + "/cancel", Map.of("reason", "Guest changed mind")).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("OVERRIDE_REQUIRED"));
    post(cashier, "/api/v1/orders/" + o + "/items/" + line + "/cancel", Map.of("reason", " ")).andExpect(status().isUnprocessableEntity());
    var tok = body(post(cashier, "/api/v1/auth/override", Map.of("outletId", f.a().outlet(), "pin", "4821")).andReturn()).get("overrideToken").asText();
    mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/orders/" + o + "/items/" + line + "/cancel").header("Authorization", "Bearer " + cashier.token()).header("X-Override-Token", tok)
        .contentType("application/json").content("{\"reason\":\"Guest changed mind\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.items[0].status").value("CANCELLED")).andExpect(jsonPath("$.order.subtotal").value("0.00"));
    // owner cancels a sent line without a token (implicit approval); the audit row records the approver
    add(f, o, f.curry(), "1"); post(f.a(), "/api/v1/orders/" + o + "/kots", Map.of());
    var line2 = body(get(f.a(), "/api/v1/orders/" + o).andReturn()).at("/items/1/id").asText();
    post(f.a(), "/api/v1/orders/" + o + "/items/" + line2 + "/cancel", Map.of("reason", "Out of stock")).andExpect(status().isOk());
    post(f.a(), "/api/v1/orders/" + o + "/items/" + line2 + "/cancel", Map.of("reason", "again")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ITEM_ALREADY_CANCELLED"));
    assertTrue(jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='ORDER_ITEM_CANCELLED'", Integer.class, f.a().tenant()) >= 2);
  }
  @Test void cancelOrderRules() throws Exception {
    var f = fixture(); var cashier = staff(f.a(), "CASHIER");
    var empty = dineIn(f, f.table());
    post(cashier, "/api/v1/orders/" + empty + "/cancel", Map.of("reason", "Walked out")).andExpect(status().isOk()).andExpect(jsonPath("$.order.status").value("CANCELLED"));
    get(f.a(), "/api/v1/floor/tables?outletId=" + f.a().outlet()).andExpect(jsonPath("$[0].status").value("FREE"));
    post(f.a(), "/api/v1/orders/" + empty + "/cancel", Map.of("reason", "again")).andExpect(status().isConflict());
    post(f.a(), "/api/v1/orders/" + empty + "/items", Map.of("menuItemId", f.naan(), "quantity", "1")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORDER_CLOSED"));
    var sent = dineIn(f, f.table2()); add(f, sent, f.naan(), "1"); post(f.a(), "/api/v1/orders/" + sent + "/kots", Map.of());
    post(cashier, "/api/v1/orders/" + sent + "/cancel", Map.of("reason", "Walked out")).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("OVERRIDE_REQUIRED"));
    post(f.a(), "/api/v1/orders/" + sent + "/cancel", Map.of("reason", "Walked out")).andExpect(status().isOk());
    get(f.a(), "/api/v1/orders/" + sent).andExpect(jsonPath("$.kots[0].status").value("CANCELLED")).andExpect(jsonPath("$.items[0].status").value("CANCELLED"));
  }
  @Test void transferAndMerge() throws Exception {
    var f = fixture(); var o1 = dineIn(f, f.table()); add(f, o1, f.naan(), "1"); post(f.a(), "/api/v1/orders/" + o1 + "/kots", Map.of());
    post(f.a(), "/api/v1/orders/" + o1 + "/transfer", Map.of("tableId", f.table())).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("SAME_TABLE"));
    post(f.a(), "/api/v1/orders/" + o1 + "/transfer", Map.of("tableId", f.table2())).andExpect(status().isOk()).andExpect(jsonPath("$.order.tableName").value("T2"));
    var o2 = dineIn(f, f.table()); add(f, o2, f.curry(), "2");
    post(f.a(), "/api/v1/orders/" + o1 + "/transfer", Map.of("tableId", f.table())).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TABLE_OCCUPIED"));
    post(f.a(), "/api/v1/orders/" + o1 + "/merge", Map.of("sourceOrderId", o1)).andExpect(status().isUnprocessableEntity());
    post(f.a(), "/api/v1/orders/" + o1 + "/merge", Map.of("sourceOrderId", o2)).andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(2))).andExpect(jsonPath("$.order.subtotal").value("480.00"));
    get(f.a(), "/api/v1/orders/" + o2).andExpect(jsonPath("$.order.status").value("CANCELLED"));
    assertEquals("MERGED_INTO:1", jdbc.queryForObject("select cancel_reason from orders where id=?", String.class, o2));
    get(f.a(), "/api/v1/floor/tables?outletId=" + f.a().outlet()).andExpect(jsonPath("$[0].status").value("FREE")).andExpect(jsonPath("$[1].status").value("OCCUPIED"));
    post(f.a(), "/api/v1/orders/" + o1 + "/merge", Map.of("sourceOrderId", o2)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORDER_NOT_OPEN"));
  }
  @Test void kitchenRoleAndOtherTenantsAreShutOut() throws Exception {
    var f = fixture(); var o = dineIn(f, f.table()); var kitchen = staff(f.a(), "KITCHEN"); var other = register();
    get(kitchen, "/api/v1/orders/" + o).andExpect(status().isForbidden());
    get(other, "/api/v1/orders/" + o).andExpect(status().isNotFound());
    post(other, "/api/v1/orders/" + o + "/items", Map.of("menuItemId", f.naan(), "quantity", "1")).andExpect(status().isNotFound());
    get(other, "/api/v1/orders?outletId=" + f.a().outlet()).andExpect(status().isNotFound());
    get(f.a(), "/api/v1/orders?outletId=" + f.a().outlet() + "&status=OPEN").andExpect(jsonPath("$", hasSize(1)));
  }
  @Test void orderNumbersStartAgainEachBusinessDate() throws Exception {
    var f = fixture();
    var o = dineIn(f, f.table());
    jdbc.update("update order_counters set business_date = business_date - 1 where outlet_id=?", f.a().outlet());
    jdbc.update("update orders set business_date = business_date - 1, status='CANCELLED' where id=?", o);
    post(f.a(), "/api/v1/orders", Map.of("outletId", f.a().outlet(), "orderType", "TAKEAWAY")).andExpect(jsonPath("$.order.orderNo").value(1));
  }

  @Test void parallelOrderCreatesGetDistinctConsecutiveNumbers() throws Exception {
    var f = fixture();
    var pool = java.util.concurrent.Executors.newFixedThreadPool(8); var tasks = new java.util.ArrayList<java.util.concurrent.Callable<Integer>>();
    for (int i = 0; i < 8; i++) tasks.add(() -> {
      var r = post(f.a(), "/api/v1/orders", Map.of("outletId", f.a().outlet(), "orderType", "TAKEAWAY")).andExpect(status().isCreated()).andReturn();
      return body(r).at("/order/orderNo").asInt();
    });
    var numbers = new java.util.TreeSet<Integer>();
    for (var r : pool.invokeAll(tasks)) numbers.add(r.get());
    pool.shutdown();
    assertEquals(8, numbers.size(), "no two orders share a number");
    assertEquals(1, numbers.first()); assertEquals(8, numbers.last());
  }

  @Test void parallelKotSendsOnOneOrderCreateOnlyOneKot() throws Exception {
    var f = fixture(); var o = dineIn(f, f.table()); add(f, o, f.naan(), "1");
    var pool = java.util.concurrent.Executors.newFixedThreadPool(6); var tasks = new java.util.ArrayList<java.util.concurrent.Callable<Integer>>();
    for (int i = 0; i < 6; i++) tasks.add(() -> post(f.a(), "/api/v1/orders/" + o + "/kots", Map.of()).andReturn().getResponse().getStatus());
    int created = 0, refused = 0;
    for (var r : pool.invokeAll(tasks)) { int st = r.get(); if (st == 201) created++; else if (st == 409) refused++; }
    pool.shutdown();
    assertEquals(1, created, "the draft line is sent once");
    assertEquals(5, refused, "the other sends find nothing left to send");
    get(f.a(), "/api/v1/orders/" + o).andExpect(jsonPath("$.kots", hasSize(1))).andExpect(jsonPath("$.kots[0].kotNo").value(1));
  }
}
