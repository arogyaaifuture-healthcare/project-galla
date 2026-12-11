package app.galla;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The billing pack: what a counter saves so it can work out a bill with no internet. */
class BillingPackApiTest extends TenantApiBase {
  @Test void packCarriesSettingsServiceTaxAndEveryItemsTax() throws Exception {
    var a = register();
    var tax = id(post(a, "/api/v1/tax-profiles", Map.of("name", "T5", "components", List.of(Map.of("name", "CGST", "ratePercent", "2.5"), Map.of("name", "SGST", "ratePercent", "2.5")))).andExpect(status().isCreated()));
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Mains")).andExpect(status().isCreated()));
    var taxed = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Curry", "basePrice", "100")).andExpect(status().isCreated()));
    jdbc.update("update menu_items set tax_profile_id=? where id=?", tax, taxed);
    var plain = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Water", "basePrice", "20")).andExpect(status().isCreated()));
    jdbc.update("update outlets set prices_include_tax=true, round_off_mode='NEAREST_1', service_charge_percent=10, service_charge_tax_profile_id=?, cashier_discount_limit_percent=5 where id=?", tax, a.outlet());
    get(a, "/api/v1/sync/billing-pack?outletId=" + a.outlet()).andExpect(status().isOk())
        .andExpect(jsonPath("$.outletId").value(a.outlet().toString())).andExpect(jsonPath("$.pricesIncludeTax").value(true)).andExpect(jsonPath("$.roundOffMode").value("NEAREST_1"))
        .andExpect(jsonPath("$.serviceChargePercent").value(closeTo(10.0, 0.001))).andExpect(jsonPath("$.cashierDiscountLimitPercent").value(closeTo(5.0, 0.001)))
        .andExpect(jsonPath("$.timezone").isNotEmpty()).andExpect(jsonPath("$.fiscalYearStartMonth").value(4)).andExpect(jsonPath("$.dayStartHour").isNumber())
        .andExpect(jsonPath("$.serviceChargeTax", hasSize(2))).andExpect(jsonPath("$.serviceChargeTax[0].name").value("CGST"))
        .andExpect(jsonPath("$.itemTaxes", hasSize(1))).andExpect(jsonPath("$.itemTaxes[0].menuItemId").value(taxed.toString())).andExpect(jsonPath("$.itemTaxes[0].parts", hasSize(2)))
        .andExpect(jsonPath("$.itemTaxes[0].parts[1].ratePercent").value(closeTo(2.5, 0.001))).andExpect(jsonPath("$.fetchedAt").isNotEmpty());
    org.junit.jupiter.api.Assertions.assertNotEquals(taxed, plain);
  }
  @Test void noServiceTaxMeansAnEmptyList() throws Exception {
    var a = register();
    get(a, "/api/v1/sync/billing-pack?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.serviceChargeTax", hasSize(0))).andExpect(jsonPath("$.itemTaxes", hasSize(0))).andExpect(jsonPath("$.shiftsRequired").value(false)).andExpect(jsonPath("$.offlineMaxHours").value(72)).andExpect(jsonPath("$.offlineUntil").isNotEmpty());
  }
  @Test void cashiersAndManagersMayReadItButKitchenMayNot() throws Exception {
    var a = register();
    for (var role : List.of("MANAGER", "CASHIER")) get(staff(a, role), "/api/v1/sync/billing-pack?outletId=" + a.outlet()).andExpect(status().isOk());
    get(staff(a, "KITCHEN"), "/api/v1/sync/billing-pack?outletId=" + a.outlet()).andExpect(status().isForbidden());
  }
  @Test void anotherRestaurantsOutletIsNotFound() throws Exception {
    var a = register(); var b = register();
    get(b, "/api/v1/sync/billing-pack?outletId=" + a.outlet()).andExpect(status().isNotFound());
  }
}
