package app.galla;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** I1: stock items, opening stock, wastage, adjustments, low stock, and the rules around them. */
class InventoryApiTest extends TenantApiBase {
  ResultActions put(Acct a, String url, Object body) throws Exception {
    return mvc.perform(MockMvcRequestBuilders.put(url).header("Authorization", "Bearer " + a.token()).contentType("application/json").content(json(body)));
  }
  UUID item(Acct a, String name, String base, String purchase, Object pack, Object reorder) throws Exception {
    var m = new HashMap<String, Object>(Map.of("name", name, "baseUnit", base, "purchaseUnit", purchase));
    if (pack != null) m.put("purchaseToBase", pack);
    if (reorder != null) m.put("reorderLevel", reorder);
    return id(post(a, "/api/v1/inventory/items", m).andExpect(status().isCreated()));
  }
  JsonNodeHolder row(Acct a, UUID item) throws Exception {
    var arr = body(get(a, "/api/v1/inventory/items?outletId=" + a.outlet()).andExpect(status().isOk()).andReturn());
    for (var n : arr) if (n.get("id").asText().equals(item.toString())) return new JsonNodeHolder(n);
    return fail("item not listed");
  }
  record JsonNodeHolder(com.fasterxml.jackson.databind.JsonNode n) {
    BigDecimal d(String f) { return new BigDecimal(n.get(f).asText()); }
  }
  void opening(Acct a, UUID item, Object qty, String unit, Object price) throws Exception {
    post(a, "/api/v1/inventory/opening", Map.of("outletId", a.outlet(), "stockItemId", item, "quantity", qty, "unit", unit, "unitPrice", price)).andExpect(status().isCreated());
  }
  Map<String, Object> waste(Acct a, UUID item, Object qty, String unit, String reason) { return Map.of("outletId", a.outlet(), "stockItemId", item, "quantity", qty, "unit", unit, "reasonCode", reason); }

  @Test void openingStockSetsQuantityAndAverageCostOnce() throws Exception {
    var a = register(); var p = item(a, "Paneer", "g", "kg", null, null);
    opening(a, p, 5, "kg", 84);
    var r = row(a, p);
    assertEquals(0, r.d("onHand").compareTo(new BigDecimal("5000")));
    assertEquals(0, r.d("avgCost").compareTo(new BigDecimal("0.084")));
    assertEquals(0, r.d("value").compareTo(new BigDecimal("420.00")));
    post(a, "/api/v1/inventory/opening", Map.of("outletId", a.outlet(), "stockItemId", p, "quantity", 1, "unit", "kg", "unitPrice", 90)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OPENING_ALREADY_SET"));
    get(a, "/api/v1/inventory/items/" + p + "/movements?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$[0].kind").value("OPENING")).andExpect(jsonPath("$.length()").value(1));
  }

  @Test void packUnitsAndUnitRulesAreChecked() throws Exception {
    var a = register();
    post(a, "/api/v1/inventory/items", Map.of("name", "Eggs", "baseUnit", "pcs", "purchaseUnit", "crate")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PACK_SIZE_REQUIRED"));
    post(a, "/api/v1/inventory/items", Map.of("name", "Milk", "baseUnit", "ml", "purchaseUnit", "kg")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("UNIT_FAMILY_MISMATCH"));
    post(a, "/api/v1/inventory/items", Map.of("name", "Oil", "baseUnit", "ml", "purchaseUnit", "l", "purchaseToBase", 900)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("UNIT_FACTOR_MISMATCH"));
    post(a, "/api/v1/inventory/items", Map.of("name", "Salt", "baseUnit", "g", "purchaseUnit", "kg", "reorderLevel", 500, "parLevel", 100)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PAR_BELOW_REORDER"));
    post(a, "/api/v1/inventory/items", Map.of("name", "Salt", "baseUnit", "kg", "purchaseUnit", "kg")).andExpect(status().isUnprocessableEntity());
    var eggs = item(a, "Eggs", "pcs", "crate", 30, null);
    opening(a, eggs, 2, "crate", 300);
    var r = row(a, eggs);
    assertEquals(0, r.d("onHand").compareTo(new BigDecimal("60")));
    assertEquals(0, r.d("avgCost").compareTo(new BigDecimal("10")));
    post(a, "/api/v1/inventory/wastage", waste(a, eggs, 1, "box", "SPILL")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("UNIT_FAMILY_MISMATCH"));
    post(a, "/api/v1/inventory/wastage", waste(a, eggs, 1, "kg", "SPILL")).andExpect(status().isUnprocessableEntity());
    post(a, "/api/v1/inventory/items", Map.of("name", "eggs", "baseUnit", "pcs", "purchaseUnit", "pcs")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DUPLICATE"));
  }

  @Test void wastageAndAdjustmentsMoveStockAtTheAverageCost() throws Exception {
    var a = register(); var p = item(a, "Paneer", "g", "kg", null, 6000);
    opening(a, p, 5, "kg", 84);
    post(a, "/api/v1/inventory/wastage", waste(a, p, 200, "g", "SPILL")).andExpect(status().isCreated());
    var r = row(a, p);
    assertEquals(0, r.d("onHand").compareTo(new BigDecimal("4800")));
    assertEquals(0, r.d("avgCost").compareTo(new BigDecimal("0.084")), "an outflow never changes the average");
    assertTrue(r.n().get("low").asBoolean(), "4.8 kg is under the 6 kg reorder level");
    get(a, "/api/v1/inventory/items?outletId=" + a.outlet() + "&low=true").andExpect(jsonPath("$.length()").value(1));
    post(a, "/api/v1/inventory/adjustments", Map.of("outletId", a.outlet(), "stockItemId", p, "quantity", 300, "unit", "g", "reasonCode", "FOUND_STOCK")).andExpect(status().isCreated());
    post(a, "/api/v1/inventory/adjustments", Map.of("outletId", a.outlet(), "stockItemId", p, "quantity", -50, "unit", "g", "reasonCode", "DATA_ENTRY_CORRECTION")).andExpect(status().isCreated());
    r = row(a, p);
    assertEquals(0, r.d("onHand").compareTo(new BigDecimal("5050")));
    assertEquals(0, r.d("avgCost").compareTo(new BigDecimal("0.084")), "found stock enters at the average");
    get(a, "/api/v1/inventory/adjustments?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3)).andExpect(jsonPath("$[2].number").value("ADJ-000001")).andExpect(jsonPath("$[2].value").value(16.8));
    get(a, "/api/v1/inventory/summary?outletId=" + a.outlet()).andExpect(jsonPath("$.items").value(1)).andExpect(jsonPath("$.lowStock").value(1));
    assertEquals(0, jdbc.queryForObject("""
        select count(*) from stock_levels l left join (select outlet_id, stock_item_id, sum(quantity_base) q from stock_movements group by 1,2) m
          on m.outlet_id=l.outlet_id and m.stock_item_id=l.stock_item_id where l.tenant_id=? and l.on_hand is distinct from coalesce(m.q,0)""", Integer.class, a.tenant()), "ledger and on-hand agree");
  }

  @Test void reasonsNeedNotesAndBigWastageNeedsABoss() throws Exception {
    var a = register(); var p = item(a, "Paneer", "g", "kg", null, null);
    opening(a, p, 5, "kg", 84);
    post(a, "/api/v1/inventory/wastage", waste(a, p, 10, "g", "OTHER")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("NOTE_REQUIRED"));
    put(a, "/api/v1/outlets/" + a.outlet() + "/inventory-settings", Map.of("negativeStockPolicy", "ALLOW", "wastageApprovalThreshold", 10)).andExpect(status().isOk()).andExpect(jsonPath("$.wastageApprovalThreshold").value(10));
    var keeper = staff(a, "INVENTORY");
    post(keeper, "/api/v1/inventory/wastage", waste(a, p, 50, "g", "SPILL")).andExpect(status().isCreated());                 // 4.20 is under the limit
    post(keeper, "/api/v1/inventory/wastage", waste(a, p, 500, "g", "SPILL")).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("APPROVAL_REQUIRED"));
    post(a, "/api/v1/inventory/wastage", waste(a, p, 500, "g", "SPILL")).andExpect(status().isCreated());                      // an owner may
    assertEquals(1, jdbc.queryForObject("select count(*) from stock_adjustments where tenant_id=? and requires_approval and approved_by is not null", Integer.class, a.tenant()));
    var cashier = staff(a, "CASHIER");
    get(cashier, "/api/v1/inventory/items?outletId=" + a.outlet()).andExpect(status().isForbidden());
    post(cashier, "/api/v1/inventory/wastage", waste(a, p, 1, "g", "SPILL")).andExpect(status().isForbidden());
  }

  @Test void negativeStockPolicyIsRespected() throws Exception {
    var a = register(); var p = item(a, "Paneer", "g", "kg", null, null);
    opening(a, p, 1, "kg", 84);
    post(a, "/api/v1/inventory/wastage", waste(a, p, 1500, "g", "SPOILAGE")).andExpect(status().isCreated());      // ALLOW: goes below zero
    assertTrue(row(a, p).n().get("negative").asBoolean());
    var q = item(a, "Butter", "g", "kg", null, null);
    opening(a, q, 1, "kg", 500);
    put(a, "/api/v1/outlets/" + a.outlet() + "/inventory-settings", Map.of("negativeStockPolicy", "BLOCK_MANUAL", "wastageApprovalThreshold", 100000)).andExpect(status().isOk());
    post(a, "/api/v1/inventory/wastage", waste(a, q, 1500, "g", "SPOILAGE")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NEGATIVE_STOCK_BLOCKED"));
    assertEquals(0, row(a, q).d("onHand").compareTo(new BigDecimal("1000")), "nothing was taken");
    assertEquals(0, jdbc.queryForObject("select count(*) from stock_adjustments where stock_item_id=?", Integer.class, q), "the refused wastage left no record");
  }

  @Test void untrackedOffOrForeignItemsAreRefusedAndTenantsAreSeparate() throws Exception {
    var a = register(); var other = register(); var p = item(a, "Paneer", "g", "kg", null, null);
    patch(a, "/api/v1/inventory/items/" + p, Map.of("trackStock", false)).andExpect(status().isOk());
    post(a, "/api/v1/inventory/wastage", waste(a, p, 1, "g", "SPILL")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ITEM_NOT_TRACKED"));
    patch(a, "/api/v1/inventory/items/" + p, Map.of("trackStock", true, "active", false)).andExpect(status().isOk());
    post(a, "/api/v1/inventory/wastage", waste(a, p, 1, "g", "SPILL")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ITEM_INACTIVE"));
    get(a, "/api/v1/inventory/items?outletId=" + a.outlet()).andExpect(jsonPath("$.length()").value(0));
    get(a, "/api/v1/inventory/items?outletId=" + a.outlet() + "&inactive=true").andExpect(jsonPath("$.length()").value(1));
    get(other, "/api/v1/inventory/items?outletId=" + a.outlet()).andExpect(status().isNotFound());
    post(other, "/api/v1/inventory/wastage", Map.of("outletId", other.outlet(), "stockItemId", p, "quantity", 1, "unit", "g", "reasonCode", "SPILL")).andExpect(status().isNotFound());
    patch(other, "/api/v1/inventory/items/" + p, Map.of("name", "Stolen")).andExpect(status().isNotFound());
    get(other, "/api/v1/inventory/items/" + p + "/movements?outletId=" + other.outlet()).andExpect(status().isNotFound());
  }

  @Test void vendorsAndCategoriesWork() throws Exception {
    var a = register();
    var c = id(post(a, "/api/v1/inventory/categories", Map.of("name", "Dairy")).andExpect(status().isCreated()));
    post(a, "/api/v1/inventory/categories", Map.of("name", "dairy")).andExpect(status().isConflict());
    var v = id(post(a, "/api/v1/inventory/vendors", Map.of("name", "Sharma Dairy", "phone", "9876543210", "paymentTermsDays", 7)).andExpect(status().isCreated()));
    post(a, "/api/v1/inventory/vendors", Map.of("name", "SHARMA DAIRY")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DUPLICATE"));
    patch(a, "/api/v1/inventory/vendors/" + v, Map.of("paymentTermsDays", 15)).andExpect(status().isOk()).andExpect(jsonPath("$.paymentTermsDays").value(15));
    var m = new HashMap<String, Object>(Map.of("name", "Milk", "baseUnit", "ml", "purchaseUnit", "l", "categoryId", c, "vendorId", v));
    var milk = id(post(a, "/api/v1/inventory/items", m).andExpect(status().isCreated()));
    assertEquals("Dairy", row(a, milk).n().get("categoryName").asText());
    assertEquals("Sharma Dairy", row(a, milk).n().get("vendorName").asText());
    get(a, "/api/v1/inventory/items?outletId=" + a.outlet() + "&q=mil").andExpect(jsonPath("$.length()").value(1));
    get(a, "/api/v1/inventory/items?outletId=" + a.outlet() + "&q=zzz").andExpect(jsonPath("$.length()").value(0));
    get(a, "/api/v1/inventory/units").andExpect(status().isOk()).andExpect(jsonPath("$[?(@.code=='kg')]").exists());
  }

  ResultActions patch(Acct a, String url, Object body) throws Exception {
    return mvc.perform(MockMvcRequestBuilders.patch(url).header("Authorization", "Bearer " + a.token()).contentType("application/json").content(json(body)));
  }
}
