package app.galla;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** I4: stock counts with four-eyes approval, and the stock reports. Paneer: 5 kg opening at 84 per kg (0.084 per gram). */
class StockCountApiTest extends TenantApiBase {
  record Fx(Acct a, UUID paneer) {}
  static final String C = "/api/v1/inventory/counts";

  ResultActions put(Acct a, String url, Object body) throws Exception {
    return mvc.perform(MockMvcRequestBuilders.put(url).header("Authorization", "Bearer " + a.token()).contentType("application/json").content(json(body)));
  }
  Fx fixture() throws Exception {
    var a = register();
    var p = id(post(a, "/api/v1/inventory/items", Map.of("name", "Paneer", "baseUnit", "g", "purchaseUnit", "kg")).andExpect(status().isCreated()));
    post(a, "/api/v1/inventory/opening", Map.of("outletId", a.outlet(), "stockItemId", p, "quantity", 5, "unit", "kg", "unitPrice", 84)).andExpect(status().isCreated());
    return new Fx(a, p);
  }
  UUID start(Fx f, boolean blind) throws Exception {
    return id(post(f.a(), C, Map.of("outletId", f.a().outlet(), "scope", "FULL", "blind", blind)).andExpect(status().isCreated()).andExpect(jsonPath("$.number").value("CNT-000001")));
  }
  ResultActions count(Fx f, UUID c, String qty, String unit) throws Exception {
    return put(f.a(), C + "/" + c + "/lines", Map.of("lines", List.of(Map.of("stockItemId", f.paneer(), "quantity", qty, "unit", unit))));
  }
  BigDecimal onHand(Fx f) { return jdbc.queryForObject("select on_hand from stock_levels where outlet_id=? and stock_item_id=?", BigDecimal.class, f.a().outlet(), f.paneer()); }

  @Test void aCountPostsTheDifferenceOnlyAfterSomeoneElseApproves() throws Exception {
    var f = fixture(); var a = f.a(); var mgr = staff(a, "MANAGER"); var c = start(f, false);
    get(a, C + "/" + c).andExpect(jsonPath("$.items").value(1)).andExpect(jsonPath("$.lines[0].systemQty").value(5000.0));
    count(f, c, "4.5", "kg").andExpect(status().isOk()).andExpect(jsonPath("$.counted").value(1));
    post(a, C + "/" + c + "/submit", Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUBMITTED")).andExpect(jsonPath("$.lines[0].varianceQty").value(-500.0)).andExpect(jsonPath("$.varianceValue").value(-42.0));
    assertEquals(0, new BigDecimal("5000").compareTo(onHand(f)));                                     // nothing posted yet
    post(a, C + "/" + c + "/approve", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COUNT_FOUR_EYES"));
    post(mgr, C + "/" + c + "/approve", Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));
    assertEquals(0, new BigDecimal("4500").compareTo(onHand(f)));
    assertEquals(0, new BigDecimal("-500").compareTo(jdbc.queryForObject("select quantity_base from stock_movements where kind='COUNT_VARIANCE' and ref_id=?", BigDecimal.class, c)));
    post(mgr, C + "/" + c + "/approve", Map.of()).andExpect(status().isConflict());
    count(f, c, "1", "kg").andExpect(status().isConflict());
  }

  @Test void foundStockEntersAtTheCurrentAverageAndUncountedItemsPostNothing() throws Exception {
    var f = fixture(); var a = f.a(); var mgr = staff(a, "MANAGER");
    post(a, "/api/v1/inventory/items", Map.of("name", "Butter", "baseUnit", "g", "purchaseUnit", "kg")).andExpect(status().isCreated());
    var c = start(f, false);
    get(a, C + "/" + c).andExpect(jsonPath("$.items").value(2));
    count(f, c, "5200", "g").andExpect(status().isOk());
    post(a, C + "/" + c + "/submit", Map.of()).andExpect(status().isOk());
    post(mgr, C + "/" + c + "/approve", Map.of()).andExpect(status().isOk());
    assertEquals(0, new BigDecimal("5200").compareTo(onHand(f)));
    assertEquals(0, new BigDecimal("0.084").compareTo(jdbc.queryForObject("select unit_cost from stock_movements where kind='COUNT_VARIANCE' and ref_id=?", BigDecimal.class, c)));
    assertEquals(1, jdbc.queryForObject("select count(*) from stock_movements where kind='COUNT_VARIANCE' and ref_id=?", Integer.class, c));
  }

  @Test void aBlindCountHidesTheSystemQuantityUntilItIsSubmittedAndShowsWhatMovedSinceTheFreeze() throws Exception {
    var f = fixture(); var a = f.a(); var c = start(f, true);
    get(a, C + "/" + c).andExpect(jsonPath("$.lines[0].systemQty").doesNotExist()).andExpect(jsonPath("$.varianceValue").doesNotExist());
    post(a, "/api/v1/inventory/wastage", Map.of("outletId", a.outlet(), "stockItemId", f.paneer(), "quantity", "100", "unit", "g", "reasonCode", "SPILL")).andExpect(status().isCreated());
    count(f, c, "4900", "g").andExpect(status().isOk());
    post(a, C + "/" + c + "/submit", Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.lines[0].systemQty").value(5000.0)).andExpect(jsonPath("$.lines[0].movedSinceFreeze").value(-100.0));
  }

  @Test void badCountsAreRefusedClearly() throws Exception {
    var f = fixture(); var a = f.a(); var c = start(f, false);
    post(a, C + "/" + c + "/submit", Map.of()).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("NOTHING_COUNTED"));
    count(f, c, "1", "ml").andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("UNIT_FAMILY_MISMATCH"));
    put(a, C + "/" + c + "/lines", Map.of("lines", List.of(Map.of("stockItemId", UUID.randomUUID(), "quantity", "1")))).andExpect(status().isNotFound());
    count(f, c, "-1", "g").andExpect(status().isUnprocessableEntity());
    post(a, C, Map.of("outletId", a.outlet(), "scope", "CATEGORY")).andExpect(status().isUnprocessableEntity());
    post(a, C, Map.of("outletId", a.outlet(), "scope", "SELECTED")).andExpect(status().isUnprocessableEntity());
    post(a, C, Map.of("outletId", a.outlet(), "scope", "WEIRD")).andExpect(status().isUnprocessableEntity());
    var empty = register();
    post(empty, C, Map.of("outletId", empty.outlet(), "scope", "FULL")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("NO_ITEMS"));
    assertEquals(0, jdbc.queryForObject("select count(*) from stock_counts where tenant_id=(select tenant_id from outlets where id=?)", Integer.class, empty.outlet()));
  }

  @Test void cancellingAPostsNothing() throws Exception {
    var f = fixture(); var a = f.a(); var c = start(f, false);
    count(f, c, "1", "kg").andExpect(status().isOk());
    post(a, C + "/" + c + "/cancel", Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
    post(a, C + "/" + c + "/cancel", Map.of()).andExpect(status().isConflict());
    assertEquals(0, new BigDecimal("5000").compareTo(onHand(f)));
    get(a, C + "?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("CANCELLED"));
  }

  @Test void wastageAndDeadStockReports() throws Exception {
    var f = fixture(); var a = f.a();
    post(a, "/api/v1/inventory/wastage", Map.of("outletId", a.outlet(), "stockItemId", f.paneer(), "quantity", "200", "unit", "g", "reasonCode", "SPOILAGE")).andExpect(status().isCreated());
    var d = jdbc.queryForObject("select business_date from stock_movements where kind='WASTAGE' and outlet_id=?", java.sql.Date.class, a.outlet()).toString();
    get(a, "/api/v1/inventory/reports/wastage?outletId=" + a.outlet() + "&from=" + d + "&to=" + d).andExpect(status().isOk()).andExpect(jsonPath("$[0].reasonCode").value("SPOILAGE")).andExpect(jsonPath("$[0].quantity").value(200.0)).andExpect(jsonPath("$[0].value").value(16.8));
    get(a, "/api/v1/inventory/reports/wastage?outletId=" + a.outlet() + "&from=" + d + "&to=2000-01-01").andExpect(status().isUnprocessableEntity());
    get(a, "/api/v1/inventory/reports/consumption?outletId=" + a.outlet() + "&from=" + d + "&to=" + d).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    get(a, "/api/v1/inventory/reports/purchases?outletId=" + a.outlet() + "&from=" + d + "&to=" + d).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    get(a, "/api/v1/inventory/reports/dead-stock?outletId=" + a.outlet() + "&days=7").andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());   // the wastage was an outflow today
    get(a, "/api/v1/inventory/reports/dead-stock?outletId=" + a.outlet() + "&days=3").andExpect(status().isUnprocessableEntity());
    var g = fixture();
    get(g.a(), "/api/v1/inventory/reports/dead-stock?outletId=" + g.a().outlet() + "&days=30").andExpect(status().isOk()).andExpect(jsonPath("$[0].itemName").value("Paneer")).andExpect(jsonPath("$[0].value").value(420.0));
  }

  @Test void anotherRestaurantCannotSeeOrUseYourCountsAndCashiersCannotCount() throws Exception {
    var f = fixture(); var a = f.a(); var other = register(); var c = start(f, false);
    get(other, C + "/" + c).andExpect(status().isNotFound());
    post(other, C + "/" + c + "/submit", Map.of()).andExpect(status().isNotFound());
    post(other, C, Map.of("outletId", a.outlet(), "scope", "FULL")).andExpect(status().isNotFound());
    get(other, C + "?outletId=" + a.outlet()).andExpect(status().isNotFound());
    var cashier = staff(a, "CASHIER");
    get(cashier, C + "?outletId=" + a.outlet()).andExpect(status().isForbidden());
    post(cashier, C, Map.of("outletId", a.outlet(), "scope", "FULL")).andExpect(status().isForbidden());
  }
}
