package app.galla;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.Map;
import org.junit.jupiter.api.Test;

/** Photo to menu with no AI set up: a clear message, nothing is saved, and only owners and managers can ask. */
class MenuReaderApiTest extends TenantApiBase {
  @Test void withoutAiTheOwnerIsToldPlainlyAndOthersAreRefused() throws Exception {
    var a = register();
    get(a, "/api/v1/menu/photo-import/status").andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false));
    post(a, "/api/v1/menu/photo-import", Map.of("mediaType", "image/jpeg", "imageBase64", "AAAA")).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_OFF"));
    post(a, "/api/v1/menu/photo-import", Map.of("mediaType", "image/gif", "imageBase64", "AAAA")).andExpect(status().isUnprocessableEntity());
    post(a, "/api/v1/menu/photo-import", Map.of("mediaType", "image/png", "imageBase64", "")).andExpect(status().isUnprocessableEntity());
    var cashier = staff(a, "CASHIER");
    get(cashier, "/api/v1/menu/photo-import/status").andExpect(status().isForbidden());
    post(cashier, "/api/v1/menu/photo-import", Map.of("mediaType", "image/png", "imageBase64", "AAAA")).andExpect(status().isForbidden());
  }
}
