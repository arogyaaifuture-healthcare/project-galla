package app.galla;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** H7: with no Meta credentials on the server (the default) nothing can be switched on or sent, and the callback refuses strangers. */
class WhatsappAutoOffApiTest extends TenantApiBase {
  @Test void offByDefaultAndExplainsWhy() throws Exception {
    var a = register();
    get(a, "/api/v1/whatsapp/status?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false)).andExpect(jsonPath("$.autoSend").value(false));
    mvc.perform(MockMvcRequestBuilders.put("/api/v1/outlets/" + a.outlet() + "/whatsapp-auto").header("Authorization", "Bearer " + a.token()).contentType("application/json").content(json(Map.of("enabled", true))))
        .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("WHATSAPP_NOT_ENABLED"));
    post(a, "/api/v1/bills/" + java.util.UUID.randomUUID() + "/whatsapp", Map.of("phone", "9876543210", "consentConfirmed", true, "statementShown", "ok")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("WHATSAPP_NOT_ENABLED"));
  }
  @Test void callbackRefusesStrangers() throws Exception {
    mvc.perform(MockMvcRequestBuilders.get("/api/v1/public/whatsapp/webhook?hub.mode=subscribe&hub.verify_token=x&hub.challenge=abc")).andExpect(status().isForbidden());
    mvc.perform(MockMvcRequestBuilders.post("/api/v1/public/whatsapp/webhook").contentType("application/json").content("{}").header("X-Hub-Signature-256", "sha256=00")).andExpect(status().isForbidden());
    mvc.perform(MockMvcRequestBuilders.post("/api/v1/public/whatsapp/webhook").contentType("application/json").content("{}")).andExpect(status().isForbidden());
  }
}
