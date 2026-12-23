package app.galla;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** Food-safety record-keeping: checks, temperatures that need a corrective note, expiring documents and the inspection report. */
class ComplianceApiTest extends TenantApiBase {
  ResultActions del(Acct a, String url) throws Exception { return mvc.perform(MockMvcRequestBuilders.delete(url).header("Authorization", "Bearer " + a.token()).contentType(MediaType.APPLICATION_JSON)); }

  @Test void staffTickChecksAndAnOutOfRangeTemperatureNeedsAnAction() throws Exception {
    var a = register(); var o = a.outlet();
    var check = id(post(a, "/api/v1/compliance/tasks?outletId=" + o, Map.of("name", "Wash hands before service", "kind", "CHECK")).andExpect(status().isCreated()));
    var fridge = id(post(a, "/api/v1/compliance/tasks?outletId=" + o, Map.of("name", "Fridge temperature", "kind", "TEMP", "minTemp", "0", "maxTemp", "5")).andExpect(status().isCreated()));
    var cook = staff(a, "KITCHEN");
    get(cook, "/api/v1/compliance/today?outletId=" + o).andExpect(status().isOk()).andExpect(jsonPath("$.tasks.length()").value(2)).andExpect(jsonPath("$.tasks[0].loggedToday").value(false));
    post(cook, "/api/v1/compliance/tasks/" + check + "/log", Map.of("done", true)).andExpect(status().isCreated()).andExpect(jsonPath("$.loggedToday").value(true)).andExpect(jsonPath("$.last.done").value(true));
    post(cook, "/api/v1/compliance/tasks/" + fridge + "/log", Map.of("done", true)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("VALUE_REQUIRED"));
    post(cook, "/api/v1/compliance/tasks/" + fridge + "/log", Map.of("done", true, "value", "9.5")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("CORRECTIVE_ACTION_REQUIRED"));
    post(cook, "/api/v1/compliance/tasks/" + fridge + "/log", Map.of("done", true, "value", "9.5", "note", "Moved food to the other fridge, called technician")).andExpect(status().isCreated()).andExpect(jsonPath("$.last.outOfRange").value(true));
    post(cook, "/api/v1/compliance/tasks/" + fridge + "/log", Map.of("done", true, "value", "3.0")).andExpect(status().isCreated()).andExpect(jsonPath("$.last.outOfRange").value(false));
    var day = body(get(a, "/api/v1/compliance/today?outletId=" + o).andReturn()).get("date").asText();
    get(a, "/api/v1/compliance/report?outletId=" + o + "&from=" + day + "&to=" + day).andExpect(status().isOk()).andExpect(jsonPath("$.entries").value(3)).andExpect(jsonPath("$.outOfRange").value(1));
  }

  @Test void onlyOwnerAndManagerSetUpAndReadTheReport() throws Exception {
    var a = register(); var o = a.outlet(); var cook = staff(a, "KITCHEN"); var cashier = staff(a, "CASHIER");
    post(cook, "/api/v1/compliance/tasks?outletId=" + o, Map.of("name", "X", "kind", "CHECK")).andExpect(status().isForbidden());
    post(cashier, "/api/v1/compliance/documents?outletId=" + o, Map.of("name", "Licence", "expiresOn", "2030-01-01")).andExpect(status().isForbidden());
    get(cook, "/api/v1/compliance/report?outletId=" + o + "&from=2026-01-01&to=2026-01-02").andExpect(status().isForbidden());
    var other = register();
    get(other, "/api/v1/compliance/today?outletId=" + o).andExpect(status().isNotFound());
  }

  @Test void temperatureChecksNeedAValidRange() throws Exception {
    var a = register(); var o = a.outlet();
    post(a, "/api/v1/compliance/tasks?outletId=" + o, Map.of("name", "Freezer", "kind", "TEMP")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("RANGE_REQUIRED"));
    post(a, "/api/v1/compliance/tasks?outletId=" + o, Map.of("name", "Freezer", "kind", "TEMP", "minTemp", "8", "maxTemp", "2")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("RANGE_INVALID"));
    post(a, "/api/v1/compliance/tasks?outletId=" + o, Map.of("name", "Freezer", "kind", "OTHER")).andExpect(status().isUnprocessableEntity());
  }

  @Test void documentsShowTheirExpiryAndRemovedItemsDisappear() throws Exception {
    var a = register(); var o = a.outlet();
    var soon = id(post(a, "/api/v1/compliance/documents?outletId=" + o, Map.of("name", "Pest control", "expiresOn", "2020-01-01")).andExpect(status().isCreated()));
    post(a, "/api/v1/compliance/documents?outletId=" + o, Map.of("name", "Licence", "number", "L-1", "expiresOn", "2099-01-01")).andExpect(status().isCreated());
    get(a, "/api/v1/compliance/today?outletId=" + o).andExpect(jsonPath("$.documents.length()").value(2)).andExpect(jsonPath("$.documents[0].state").value("EXPIRED")).andExpect(jsonPath("$.documents[1].state").value("OK"));
    del(a, "/api/v1/compliance/documents/" + soon).andExpect(status().isNoContent());
    get(a, "/api/v1/compliance/today?outletId=" + o).andExpect(jsonPath("$.documents.length()").value(1));
    del(a, "/api/v1/compliance/documents/" + soon).andExpect(status().isNotFound());
    get(a, "/api/v1/compliance/report?outletId=" + o + "&from=2026-02-01&to=2026-01-01").andExpect(status().isUnprocessableEntity());
  }
}
