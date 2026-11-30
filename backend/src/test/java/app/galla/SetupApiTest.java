package app.galla;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SetupApiTest extends TenantApiBase {
  Map<String, Object> gst(String name) { return Map.of("name", name, "components", List.of(Map.of("name", "CGST", "ratePercent", "2.5"), Map.of("name", "SGST", "ratePercent", "2.5"))); }

  @Test void taxProfileLifecycle() throws Exception {
    var a = register();
    var id = id(post(a, "/api/v1/tax-profiles", gst("GST 5%")).andExpect(status().isCreated()).andExpect(jsonPath("$.totalRatePercent").value("5")));
    get(a, "/api/v1/tax-profiles").andExpect(status().isOk()).andExpect(jsonPath("$[0].components", hasSize(2))).andExpect(jsonPath("$[0].components[0].name").value("CGST"));
    patch(a, "/api/v1/tax-profiles/" + id, Map.of("components", List.of(Map.of("name", "GST", "ratePercent", "12")))).andExpect(status().isOk())
        .andExpect(jsonPath("$.totalRatePercent").value("12")).andExpect(jsonPath("$.components", hasSize(1)));
    patch(a, "/api/v1/tax-profiles/" + id, Map.of("active", false)).andExpect(jsonPath("$.active").value(false));
    post(a, "/api/v1/tax-profiles", gst("GST 5%")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TAX_PROFILE_EXISTS"));
  }
  @Test void taxRulesAreValidated() throws Exception {
    var a = register();
    post(a, "/api/v1/tax-profiles", Map.of("name", "Dup", "components", List.of(Map.of("name", "X", "ratePercent", "5"), Map.of("name", "x", "ratePercent", "5"))))
        .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TAX_COMPONENT_DUPLICATE"));
    post(a, "/api/v1/tax-profiles", Map.of("name", "Big", "components", List.of(Map.of("name", "A", "ratePercent", "60"), Map.of("name", "B", "ratePercent", "50"))))
        .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TAX_RATE_TOO_HIGH"));
    post(a, "/api/v1/tax-profiles", Map.of("name", "Bad", "components", List.of(Map.of("name", "A", "ratePercent", "-1")))).andExpect(status().isUnprocessableEntity());
    post(a, "/api/v1/tax-profiles", Map.of("name", "None", "components", List.of())).andExpect(status().isUnprocessableEntity());
    patch(a, "/api/v1/tax-profiles/" + java.util.UUID.randomUUID(), Map.of("active", false)).andExpect(status().isNotFound());
  }
  @Test void tenantsCannotSeeEachOthersSetup() throws Exception {
    var a = register(); var b = register();
    post(a, "/api/v1/tax-profiles", gst("Mine")).andExpect(status().isCreated());
    get(b, "/api/v1/tax-profiles").andExpect(jsonPath("$", hasSize(0)));
    get(b, "/api/v1/floor/areas?outletId=" + a.outlet()).andExpect(status().isNotFound());
  }
  @Test void stationsAndFloor() throws Exception {
    var a = register();
    var st = id(post(a, "/api/v1/stations", Map.of("outletId", a.outlet(), "name", "Tandoor")).andExpect(status().isCreated()));
    post(a, "/api/v1/stations", Map.of("outletId", a.outlet(), "name", "Tandoor")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STATION_EXISTS"));
    patch(a, "/api/v1/stations/" + st, Map.of("active", false)).andExpect(jsonPath("$.active").value(false));
    get(a, "/api/v1/stations?outletId=" + a.outlet()).andExpect(jsonPath("$", hasSize(1)));

    var area = id(post(a, "/api/v1/floor/areas", Map.of("outletId", a.outlet(), "name", "AC Hall")).andExpect(status().isCreated()));
    post(a, "/api/v1/floor/areas", Map.of("outletId", a.outlet(), "name", "AC Hall")).andExpect(status().isConflict());
    var tbl = id(post(a, "/api/v1/floor/tables", Map.of("outletId", a.outlet(), "areaId", area, "name", "T1", "capacity", 6)).andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("FREE")).andExpect(jsonPath("$.capacity").value(6)));
    post(a, "/api/v1/floor/tables", Map.of("outletId", a.outlet(), "areaId", area, "name", "T1")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TABLE_EXISTS"));
    post(a, "/api/v1/floor/tables", Map.of("outletId", a.outlet(), "areaId", java.util.UUID.randomUUID(), "name", "T2")).andExpect(status().isNotFound());
    patch(a, "/api/v1/floor/tables/" + tbl, Map.of("capacity", 8, "name", "T1A")).andExpect(jsonPath("$.name").value("T1A")).andExpect(jsonPath("$.capacity").value(8));
    get(a, "/api/v1/floor/tables?outletId=" + a.outlet()).andExpect(jsonPath("$", hasSize(1)));
  }
  @Test void tableWithRunningOrderCannotBeDisabled() throws Exception {
    var a = register();
    var area = id(post(a, "/api/v1/floor/areas", Map.of("outletId", a.outlet(), "name", "Hall")).andExpect(status().isCreated()));
    var tbl = id(post(a, "/api/v1/floor/tables", Map.of("outletId", a.outlet(), "areaId", area, "name", "T1")).andExpect(status().isCreated()));
    jdbc.update("insert into orders(id,tenant_id,outlet_id,order_no,business_date,order_type,table_id,opened_by) values (gen_random_uuid(),?,?,1,current_date,'DINE_IN',?,?)", a.tenant(), a.outlet(), tbl, a.user());
    get(a, "/api/v1/floor/tables?outletId=" + a.outlet()).andExpect(jsonPath("$[0].status").value("OCCUPIED"));
    patch(a, "/api/v1/floor/tables/" + tbl, Map.of("active", false)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TABLE_IN_USE"));
    jdbc.update("update orders set status='BILLED' where table_id=?", tbl);
    get(a, "/api/v1/floor/tables?outletId=" + a.outlet()).andExpect(jsonPath("$[0].status").value("BILL_PENDING"));
  }
}
