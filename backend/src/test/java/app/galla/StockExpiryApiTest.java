package app.galla;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Expiry dates on stock batches. */
class StockExpiryApiTest extends TenantApiBase {
  UUID item(Acct a, String name) throws Exception {
    return id(post(a, "/api/v1/inventory/items", Map.of("name", name, "baseUnit", "g", "purchaseUnit", "kg")).andExpect(status().isCreated()));
  }
  @Test void batchesAreListedSoonestFirstWithStatusAndCanBeClosed() throws Exception {
    var a = register(); var milk = item(a, "Milk");
    var today = LocalDate.now(java.time.ZoneOffset.UTC);
    var old = id(post(a, "/api/v1/inventory/expiry", Map.of("outletId", a.outlet(), "stockItemId", milk, "quantity", 2, "expiresOn", today.minusDays(3).toString(), "note", "top shelf")).andExpect(status().isOk()));
    post(a, "/api/v1/inventory/expiry", Map.of("outletId", a.outlet(), "stockItemId", milk, "quantity", 5, "expiresOn", today.plusDays(30).toString())).andExpect(status().isOk());
    get(a, "/api/v1/inventory/expiry?outletId=" + a.outlet()).andExpect(status().isOk())
        .andExpect(jsonPath("$.lots.length()").value(2)).andExpect(jsonPath("$.lots[0].status").value("EXPIRED")).andExpect(jsonPath("$.lots[1].status").value("OK"))
        .andExpect(jsonPath("$.expired").value(1)).andExpect(jsonPath("$.soon").value(0));
    post(a, "/api/v1/inventory/expiry/" + old + "/close", Map.of("outcome", "THROWN")).andExpect(status().isOk());
    post(a, "/api/v1/inventory/expiry/" + old + "/close", Map.of("outcome", "THROWN")).andExpect(status().isNotFound());
    post(a, "/api/v1/inventory/expiry/" + old + "/close", Map.of("outcome", "LOST")).andExpect(status().isBadRequest());
    get(a, "/api/v1/inventory/expiry?outletId=" + a.outlet()).andExpect(jsonPath("$.lots.length()").value(1)).andExpect(jsonPath("$.expired").value(0));
  }
  @Test void anUnknownItemOrZeroQuantityIsRefused() throws Exception {
    var a = register();
    post(a, "/api/v1/inventory/expiry", Map.of("outletId", a.outlet(), "stockItemId", UUID.randomUUID(), "quantity", 1, "expiresOn", "2027-01-01")).andExpect(status().isNotFound());
    var milk = item(a, "Curd");
    post(a, "/api/v1/inventory/expiry", Map.of("outletId", a.outlet(), "stockItemId", milk, "quantity", 0, "expiresOn", "2027-01-01")).andExpect(status().isUnprocessableEntity());
  }
}
