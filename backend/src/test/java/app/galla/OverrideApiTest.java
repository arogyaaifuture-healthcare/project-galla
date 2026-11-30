package app.galla;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import app.galla.override.OverrideService;

class OverrideApiTest extends TenantApiBase {
  @Autowired OverrideService override;

  String token(Acct who, String pin) throws Exception {
    return body(post(who, "/api/v1/auth/override", Map.of("outletId", who.outlet(), "pin", pin)).andExpect(status().isOk()).andReturn()).get("overrideToken").asText();
  }
  @Test void pinIsValidatedAndOnlyManagersSetIt() throws Exception {
    var owner = register(); var cashier = staff(owner, "CASHIER");
    mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/v1/users/me/pin").header("Authorization", "Bearer " + cashier.token())
        .contentType("application/json").content("{\"pin\":\"1234\"}")).andExpect(status().isForbidden());
    mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/v1/users/me/pin").header("Authorization", "Bearer " + owner.token())
        .contentType("application/json").content("{\"pin\":\"12\"}")).andExpect(status().isUnprocessableEntity());
    mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/v1/users/me/pin").header("Authorization", "Bearer " + owner.token())
        .contentType("application/json").content("{\"pin\":\"4821\"}")).andExpect(status().isNoContent());
    assertNotEquals("4821", jdbc.queryForObject("select pin_hash from users where id=?", String.class, owner.user()));
  }
  void setPin(Acct a, String pin) { override.setPin(a.tenant(), a.user(), pin); }
  static void assertNotEquals(Object a, Object b) { org.junit.jupiter.api.Assertions.assertNotEquals(a, b); }

  @Test void tokenIsSingleUseBoundAndOwnersApproveThemselves() throws Exception {
    var owner = register(); setPin(owner, "4821"); var cashier = staff(owner, "CASHIER"); var other = staff(owner, "CASHIER");
    var tok = token(cashier, "4821");
    var approver = override.approve(owner.tenant(), cashier.user(), "CASHIER", owner.outlet(), tok);
    org.junit.jupiter.api.Assertions.assertEquals(owner.user(), approver);
    // used once only
    var ex = org.junit.jupiter.api.Assertions.assertThrows(app.galla.common.ApiException.class, () -> override.approve(owner.tenant(), cashier.user(), "CASHIER", owner.outlet(), tok));
    org.junit.jupiter.api.Assertions.assertEquals("OVERRIDE_REQUIRED", ex.code());
    // bound to the requester
    var tok2 = token(cashier, "4821");
    org.junit.jupiter.api.Assertions.assertThrows(app.galla.common.ApiException.class, () -> override.approve(owner.tenant(), other.user(), "CASHIER", owner.outlet(), tok2));
    // missing token
    org.junit.jupiter.api.Assertions.assertThrows(app.galla.common.ApiException.class, () -> override.approve(owner.tenant(), cashier.user(), "CASHIER", owner.outlet(), null));
    // owners and managers approve themselves
    org.junit.jupiter.api.Assertions.assertEquals(owner.user(), override.approve(owner.tenant(), owner.user(), "OWNER", owner.outlet(), null));
  }
  @Test void expiredTokenIsRejected() throws Exception {
    var owner = register(); setPin(owner, "4821"); var cashier = staff(owner, "CASHIER");
    var tok = token(cashier, "4821");
    jdbc.update("update override_tokens set expires_at = now() - interval '1 second' where requested_by=?", cashier.user());
    org.junit.jupiter.api.Assertions.assertThrows(app.galla.common.ApiException.class, () -> override.approve(owner.tenant(), cashier.user(), "CASHIER", owner.outlet(), tok));
  }
  @Test void wrongPinsLockTheRequesterForThirtySeconds() throws Exception {
    var owner = register(); setPin(owner, "4821"); var cashier = staff(owner, "CASHIER");
    for (int i = 0; i < 5; i++) post(cashier, "/api/v1/auth/override", Map.of("outletId", cashier.outlet(), "pin", "0000")).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("PIN_INVALID"));
    post(cashier, "/api/v1/auth/override", Map.of("outletId", cashier.outlet(), "pin", "4821")).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("PIN_LOCKED"));
    jdbc.update("update users set pin_locked_until = now() - interval '1 second' where id=?", cashier.user());
    post(cashier, "/api/v1/auth/override", Map.of("outletId", cashier.outlet(), "pin", "4821")).andExpect(status().isOk());
  }
  @Test void unknownOutletAndNoManagerPin() throws Exception {
    var owner = register(); var cashier = staff(owner, "CASHIER");
    post(cashier, "/api/v1/auth/override", Map.of("outletId", UUID.randomUUID(), "pin", "4821")).andExpect(status().isNotFound());
    post(cashier, "/api/v1/auth/override", Map.of("outletId", cashier.outlet(), "pin", "4821")).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("PIN_INVALID"));
  }
}
