package app.galla;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** Everyday-billing settings, reason codes and per-outlet role permissions (plan 25, Phase 1B first slice). */
class PolicyApiTest extends TenantApiBase {
  private ResultActions put(Acct a, String url, Object body) throws Exception {
    return mvc.perform(MockMvcRequestBuilders.put(url).header("Authorization", "Bearer " + a.token()).contentType("application/json").content(json(body)));
  }
  private Map<String, Object> legacy() { return new HashMap<>(Map.of("pricesIncludeTax", false, "roundOffMode", "NEAREST_1", "serviceChargePercent", "0", "cashierDiscountLimitPercent", "0")); }
  private String settings(Acct a) { return "/api/v1/billing-settings?outletId=" + a.outlet(); }

  @Test void everydaySettingsStartWithSafeDefaultsAndAreSavedByTheOwnerOnly() throws Exception {
    var a = register();
    get(a, settings(a)).andExpect(jsonPath("$.packagingMode").value("NONE")).andExpect(jsonPath("$.packagingFlatCharge").value("0.00")).andExpect(jsonPath("$.ncTaxMode").value("ZERO_TAX"))
        .andExpect(jsonPath("$.openItemsEnabled").value(false)).andExpect(jsonPath("$.openItemMaxPrice").value("500.00")).andExpect(jsonPath("$.tipsEnabled").value(true))
        .andExpect(jsonPath("$.shiftsRequired").value(false)).andExpect(jsonPath("$.creditSalesEnabled").value(false)).andExpect(jsonPath("$.packagingOrderTypes[0]").value("TAKEAWAY"));

    var tax = id(post(a, "/api/v1/tax-profiles", Map.of("name", "GST 5", "components", List.of(Map.of("name", "GST", "ratePercent", "5")))).andExpect(status().isCreated()));
    var b = legacy(); b.put("packagingMode", "FLAT_PER_ORDER"); b.put("packagingFlatCharge", "12.5"); b.put("packagingOrderTypes", List.of("DELIVERY")); b.put("packagingTaxProfileId", tax);
    b.put("ncTaxMode", "TAX_ON_LIST_PRICE"); b.put("openItemsEnabled", true); b.put("openItemMaxPrice", "750"); b.put("tipsEnabled", false); b.put("shiftsRequired", true); b.put("creditSalesEnabled", true);
    put(a, settings(a), b).andExpect(status().isOk()).andExpect(jsonPath("$.packagingMode").value("FLAT_PER_ORDER")).andExpect(jsonPath("$.packagingFlatCharge").value("12.50"))
        .andExpect(jsonPath("$.packagingOrderTypes.length()").value(1)).andExpect(jsonPath("$.packagingTaxProfileId").value(tax.toString())).andExpect(jsonPath("$.ncTaxMode").value("TAX_ON_LIST_PRICE"))
        .andExpect(jsonPath("$.openItemMaxPrice").value("750.00")).andExpect(jsonPath("$.tipsEnabled").value(false)).andExpect(jsonPath("$.shiftsRequired").value(true)).andExpect(jsonPath("$.creditSalesEnabled").value(true));
    assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='BILLING_SETTINGS_CHANGED'", Integer.class, a.tenant()));

    // an old-style save that leaves the new fields out keeps them
    var old = legacy(); old.put("serviceChargePercent", "5");
    put(a, settings(a), old).andExpect(status().isOk()).andExpect(jsonPath("$.serviceChargePercent").value("5")).andExpect(jsonPath("$.packagingMode").value("FLAT_PER_ORDER")).andExpect(jsonPath("$.creditSalesEnabled").value(true));

    // checks that would otherwise reach the database constraints
    var bad = legacy(); bad.put("packagingMode", "FLAT_PER_ORDER"); bad.put("packagingFlatCharge", "0");
    put(a, settings(a), bad).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PACKAGING_CHARGE_REQUIRED"));
    bad = legacy(); bad.put("packagingOrderTypes", List.of()); put(a, settings(a), bad).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PACKAGING_ORDER_TYPES"));
    bad = legacy(); bad.put("openItemMaxPrice", "0"); put(a, settings(a), bad).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("OPEN_ITEM_MAX_PRICE"));
    bad = legacy(); bad.put("packagingMode", "ALWAYS"); put(a, settings(a), bad).andExpect(status().isUnprocessableEntity());
    bad = legacy(); bad.put("packagingOrderTypes", List.of("PICKUP")); put(a, settings(a), bad).andExpect(status().isUnprocessableEntity());
    bad = legacy(); bad.put("openItemMaxPrice", "12.345"); put(a, settings(a), bad).andExpect(status().isUnprocessableEntity());
    bad = legacy(); bad.put("packagingTaxProfileId", UUID.randomUUID()); put(a, settings(a), bad).andExpect(status().isNotFound());
    put(register(), settings(a), legacy()).andExpect(status().isNotFound());

    // a manager may still save the old fields, but cannot change the new ones
    var manager = staff(a, "MANAGER");
    var same = legacy(); same.put("serviceChargePercent", "8"); put(manager, settings(a), same).andExpect(status().isOk()).andExpect(jsonPath("$.creditSalesEnabled").value(true));
    var change = legacy(); change.put("creditSalesEnabled", false); put(manager, settings(a), change).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("OWNER_ONLY"));
    get(a, settings(a)).andExpect(jsonPath("$.creditSalesEnabled").value(true));
  }

  @Test void reasonCodesStartWithEditableDefaultsAndStaySeparatePerRestaurant() throws Exception {
    var a = register(); var other = register(); var cashier = staff(a, "CASHIER"); var manager = staff(a, "MANAGER");
    var nc = body(get(cashier, "/api/v1/reason-codes?kind=NC").andExpect(status().isOk()).andReturn());
    assertEquals(4, nc.size()); assertEquals("NC", nc.get(0).get("kind").asText());
    assertEquals(4 + 4 + 4 + 3, body(get(a, "/api/v1/reason-codes").andReturn()).size(), "every kind has its starting list");
    get(a, "/api/v1/reason-codes?kind=BOGUS").andExpect(status().isUnprocessableEntity());

    post(cashier, "/api/v1/reason-codes", Map.of("kind", "NC", "code", "BIRTHDAY", "label", "Birthday")).andExpect(status().isForbidden());
    var id = id(post(manager, "/api/v1/reason-codes", Map.of("kind", "NC", "code", "BIRTHDAY", "label", " Birthday treat ")).andExpect(status().isCreated()).andExpect(jsonPath("$.label").value("Birthday treat")));
    post(a, "/api/v1/reason-codes", Map.of("kind", "NC", "code", "BIRTHDAY", "label", "Again")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REASON_CODE_EXISTS"));
    post(a, "/api/v1/reason-codes", Map.of("kind", "NC", "code", "bad code", "label", "x")).andExpect(status().isUnprocessableEntity());
    post(a, "/api/v1/reason-codes", Map.of("kind", "OTHER", "code", "ABC", "label", "x")).andExpect(status().isUnprocessableEntity());
    post(a, "/api/v1/reason-codes", Map.of("kind", "REFUND", "code", "BIRTHDAY", "label", "Same code, other list")).andExpect(status().isCreated());

    put(a, "/api/v1/reason-codes/" + id, Map.of("label", "Birthday")).andExpect(status().isOk()).andExpect(jsonPath("$.label").value("Birthday")).andExpect(jsonPath("$.code").value("BIRTHDAY"));
    put(a, "/api/v1/reason-codes/" + id, Map.of("active", false)).andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
    put(cashier, "/api/v1/reason-codes/" + id, Map.of("active", true)).andExpect(status().isForbidden());
    put(other, "/api/v1/reason-codes/" + id, Map.of("active", true)).andExpect(status().isNotFound());
    assertEquals(5, body(get(a, "/api/v1/reason-codes?kind=NC").andReturn()).size(), "turning off keeps the row so old records stay readable");
    assertEquals(4, body(get(other, "/api/v1/reason-codes?kind=NC").andReturn()).size(), "another restaurant has its own list");
    assertEquals(4, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action like 'REASON_CODE_%'", Integer.class, a.tenant()), "two creations, one rename, one turn-off");
  }

  @Test void ownerChoosesWhoMayAddOpenItemsPerOutlet() throws Exception {
    var a = register(); var manager = staff(a, "MANAGER");
    var url = "/api/v1/outlets/" + a.outlet() + "/role-permissions";
    var list = body(get(a, url).andExpect(status().isOk()).andReturn());
    assertEquals(7, list.size());
    for (var p : list) {
      boolean expected = p.get("role").asText().equals("OWNER") || p.get("role").asText().equals("MANAGER");
      assertEquals(expected, p.get("allowed").asBoolean(), p.get("role").asText()); assertFalse(p.get("custom").asBoolean());
    }
    put(a, url, Map.of("permissions", List.of(Map.of("role", "CASHIER", "permission", "OPEN_ITEM", "allowed", true), Map.of("role", "MANAGER", "permission", "OPEN_ITEM", "allowed", false)))).andExpect(status().isOk());
    var after = body(get(a, url).andReturn());
    for (var p : after) {
      var role = p.get("role").asText();
      if (role.equals("CASHIER")) { assertTrue(p.get("allowed").asBoolean()); assertTrue(p.get("custom").asBoolean()); }
      if (role.equals("MANAGER")) { assertFalse(p.get("allowed").asBoolean()); assertTrue(p.get("custom").asBoolean()); }
      if (role.equals("CAPTAIN")) { assertFalse(p.get("allowed").asBoolean()); assertFalse(p.get("custom").asBoolean()); }
    }
    put(a, url, Map.of("permissions", List.of(Map.of("role", "CASHIER", "permission", "OPEN_ITEM", "allowed", false)))).andExpect(status().isOk());
    assertEquals(1, jdbc.queryForObject("select count(*) from outlet_role_permissions where outlet_id=? and role='CASHIER'", Integer.class, a.outlet()), "the row is updated, not duplicated");
    put(a, url, Map.of("permissions", List.of(Map.of("role", "OWNER", "permission", "OPEN_ITEM", "allowed", false)))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("OWNER_ALWAYS_ALLOWED"));
    put(a, url, Map.of("permissions", List.of(Map.of("role", "BOSS", "permission", "OPEN_ITEM", "allowed", true)))).andExpect(status().isUnprocessableEntity());
    put(a, url, Map.of("permissions", List.of(Map.of("role", "CASHIER", "permission", "REFUND", "allowed", true)))).andExpect(status().isUnprocessableEntity());
    put(a, url, Map.of("permissions", List.of())).andExpect(status().isUnprocessableEntity());
    get(manager, url).andExpect(status().isForbidden());
    put(manager, url, Map.of("permissions", List.of(Map.of("role", "CASHIER", "permission", "OPEN_ITEM", "allowed", true)))).andExpect(status().isForbidden());
    get(register(), url).andExpect(status().isNotFound());
    assertEquals(3, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='ROLE_PERMISSION_CHANGED'", Integer.class, a.tenant()));
  }
}
