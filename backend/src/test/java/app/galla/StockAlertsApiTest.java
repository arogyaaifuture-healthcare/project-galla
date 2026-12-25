package app.galla;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** Price-rise and low-margin alerts, the stock variance report, and reasons for a transfer shortfall. */
class StockAlertsApiTest extends TenantApiBase {
  static final String P = "/api/v1/purchasing", I = "/api/v1/inventory";

  ResultActions put(Acct a, String url, Object body) throws Exception {
    return mvc.perform(MockMvcRequestBuilders.put(url).header("Authorization", "Bearer " + a.token()).contentType("application/json").content(json(body)));
  }
  UUID paneer(Acct a) throws Exception { return id(post(a, I + "/items", Map.of("name", "Paneer", "baseUnit", "g", "purchaseUnit", "kg")).andExpect(status().isCreated())); }
  void buy(Acct a, UUID vendor, UUID item, String invoice, String price) throws Exception {
    var g = id(post(a, P + "/receipts", Map.of("outletId", a.outlet(), "vendorId", vendor, "invoiceDate", LocalDate.now().toString(), "invoiceNumber", invoice,
        "lines", List.of(Map.of("stockItemId", item, "quantity", "5", "unitPrice", price)))).andExpect(status().isCreated()));
    post(a, P + "/receipts/" + g + "/post", Map.of()).andExpect(status().isOk());
  }
  UUID branch(Acct a) {
    return jdbc.queryForObject("insert into outlets (tenant_id, code, name, country_code, timezone, currency_code, currency_symbol, prices_include_tax, fiscal_year_start_month) "
        + "select tenant_id, 'B2', 'Branch', country_code, timezone, currency_code, currency_symbol, prices_include_tax, fiscal_year_start_month from outlets where id = ? returning id", UUID.class, a.outlet());
  }

  @Test void aRisenSupplierPriceShowsWithTheDishesThatUseItAndLowMarginDishesAreListed() throws Exception {
    var a = register(); var p = paneer(a);
    var vendor = id(post(a, I + "/vendors", Map.of("name", "Fresh Dairy")).andExpect(status().isCreated()));
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Starters")).andExpect(status().isCreated()));
    var tikka = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Paneer Tikka", "basePrice", "200.00")).andExpect(status().isCreated()));
    put(a, I + "/recipes/MENU_ITEM/" + tikka + "?outletId=" + a.outlet(), Map.of("lines", List.of(Map.of("stockItemId", p, "quantity", "100", "unit", "g")))).andExpect(status().isOk());
    buy(a, vendor, p, "A1", "80");
    get(a, I + "/reports/price-alerts?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.priceRises.length()").value(0));   // one purchase: nothing to compare
    buy(a, vendor, p, "A2", "100");
    get(a, I + "/reports/price-alerts?outletId=" + a.outlet() + "&days=30&minMargin=99").andExpect(status().isOk())
        .andExpect(jsonPath("$.priceRises.length()").value(1)).andExpect(jsonPath("$.priceRises[0].name").value("Paneer")).andExpect(jsonPath("$.priceRises[0].perUnit").value("kg"))
        .andExpect(jsonPath("$.priceRises[0].previousPrice").value(80.0)).andExpect(jsonPath("$.priceRises[0].latestPrice").value(100.0)).andExpect(jsonPath("$.priceRises[0].changePercent").value(25.0))
        .andExpect(jsonPath("$.priceRises[0].dishes[0]").value("Paneer Tikka"))
        .andExpect(jsonPath("$.lowMargin.length()").value(1)).andExpect(jsonPath("$.lowMargin[0].name").value("Paneer Tikka"));   // about 95% margin is under 99
    get(a, I + "/reports/price-alerts?outletId=" + a.outlet() + "&minMargin=50").andExpect(jsonPath("$.lowMargin.length()").value(0));
    get(a, I + "/reports/price-alerts?outletId=" + UUID.randomUUID()).andExpect(status().isNotFound());
    get(staff(a, "CASHIER"), I + "/reports/price-alerts?outletId=" + a.outlet()).andExpect(status().isForbidden());
  }

  @Test void varianceShowsWhatACountFoundThatNothingElseExplains() throws Exception {
    var a = register(); var p = paneer(a); var mgr = staff(a, "MANAGER");
    post(a, I + "/opening", Map.of("outletId", a.outlet(), "stockItemId", p, "quantity", 5, "unit", "kg", "unitPrice", 84)).andExpect(status().isCreated());
    var c = id(post(a, I + "/counts", Map.of("outletId", a.outlet(), "scope", "FULL", "blind", false)).andExpect(status().isCreated()));
    put(a, I + "/counts/" + c + "/lines", Map.of("lines", List.of(Map.of("stockItemId", p, "quantity", "4.5", "unit", "kg")))).andExpect(status().isOk());
    post(a, I + "/counts/" + c + "/submit", Map.of()).andExpect(status().isOk());
    post(mgr, I + "/counts/" + c + "/approve", Map.of()).andExpect(status().isOk());
    var q = "?outletId=" + a.outlet() + "&from=" + LocalDate.now().minusDays(2) + "&to=" + LocalDate.now().plusDays(2);
    get(a, I + "/reports/variance" + q).andExpect(status().isOk())
        .andExpect(jsonPath("$.rows.length()").value(1)).andExpect(jsonPath("$.rows[0].name").value("Paneer"))
        .andExpect(jsonPath("$.rows[0].found").value(-500.0)).andExpect(jsonPath("$.rows[0].foundValue").value(-42.0)).andExpect(jsonPath("$.rows[0].closing").value(4500.0))
        .andExpect(jsonPath("$.rows[0].other").value(5000.0)).andExpect(jsonPath("$.rows[0].needsCheck").value(true)).andExpect(jsonPath("$.missingValue").value(42.0));
    // a window before anything happened shows nothing
    get(a, I + "/reports/variance?outletId=" + a.outlet() + "&from=2020-01-01&to=2020-01-31").andExpect(jsonPath("$.rows.length()").value(0));
    get(a, I + "/reports/variance?outletId=" + a.outlet() + "&from=2026-12-10&to=2026-12-01").andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("BAD_DATES"));
    get(staff(a, "CASHIER"), I + "/reports/variance" + q).andExpect(status().isForbidden());
  }

  @Test void aShortTransferNeedsAReasonThatIsKeptAndNothingArrivingIsRecorded() throws Exception {
    var a = register(); var b = branch(a); var p = paneer(a);
    post(a, I + "/opening", Map.of("outletId", a.outlet(), "stockItemId", p, "quantity", 5, "unit", "kg", "unitPrice", 84)).andExpect(status().isCreated());
    UUID t = id(post(a, I + "/transfers", Map.of("fromOutletId", a.outlet(), "toOutletId", b, "lines", List.of(Map.of("stockItemId", p, "quantity", 1, "unit", "kg")))).andExpect(status().isCreated()));
    post(a, I + "/transfers/" + t + "/send", Map.of()).andExpect(status().isOk());
    post(a, I + "/transfers/" + t + "/receive", Map.of("arrived", List.of(Map.of("stockItemId", p, "quantity", 700, "unit", "g")), "reasons", Map.of(p.toString(), "STOLEN"))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("BAD_REASON"));
    post(a, I + "/transfers/" + t + "/receive", Map.of("arrived", List.of(Map.of("stockItemId", p, "quantity", 700, "unit", "g")), "reasons", Map.of(p.toString(), "DAMAGED"))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RECEIVED"));
    get(a, I + "/transfers/" + t).andExpect(jsonPath("$.lines[0].qtyReceived").value(700.0)).andExpect(jsonPath("$.lines[0].shortfallReason").value("DAMAGED"));
    // nothing arrived: zero is accepted and recorded, not treated as "arrived in full"
    UUID t2 = id(post(a, I + "/transfers", Map.of("fromOutletId", a.outlet(), "toOutletId", b, "lines", List.of(Map.of("stockItemId", p, "quantity", 1, "unit", "kg")))).andExpect(status().isCreated()));
    post(a, I + "/transfers/" + t2 + "/send", Map.of()).andExpect(status().isOk());
    post(a, I + "/transfers/" + t2 + "/receive", Map.of("arrived", List.of(Map.of("stockItemId", p, "quantity", 0, "unit", "g")), "reasons", Map.of(p.toString(), "MISSING"))).andExpect(status().isOk());
    get(a, I + "/transfers/" + t2).andExpect(jsonPath("$.lines[0].qtyReceived").value(0.0)).andExpect(jsonPath("$.lines[0].shortfallReason").value("MISSING"));
    assertEquals(0, new java.math.BigDecimal("700").compareTo(jdbc.queryForObject("select coalesce(sum(on_hand),0) from stock_levels where outlet_id=? and stock_item_id=?", java.math.BigDecimal.class, b, p)));
  }
}
