package app.galla;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** Terminals for offline billing: add, pair with a one-time code, heartbeat, switch off. */
class DeviceApiTest extends TenantApiBase {
  private ResultActions add(Acct a, String name, String series) throws Exception { return post(a, "/api/v1/devices", Map.of("outletId", a.outlet(), "name", name, "seriesCode", series)); }
  private ResultActions pair(String code) throws Exception { return mvc.perform(MockMvcRequestBuilders.post("/api/v1/devices/pair").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("pairingCode", code)))); }
  private ResultActions beat(Acct a, String key, int pending) throws Exception {
    var rq = MockMvcRequestBuilders.post("/api/v1/sync/heartbeat").header("Authorization", "Bearer " + a.token()).contentType(MediaType.APPLICATION_JSON)
        .content(json(Map.of("pendingCount", pending, "localSeq", 7, "fiscalYear", "2026-27", "appVersion", "1.0", "clientTime", Instant.now().plusSeconds(90).toString())));
    if (key != null) rq.header("X-Device-Key", key);
    return mvc.perform(rq);
  }
  private ResultActions revoke(Acct a, UUID id) throws Exception { return post(a, "/api/v1/devices/" + id + "/revoke", Map.of()); }

  @Test void ownerAddsATerminalAndItPairsOnceWithTheCode() throws Exception {
    var a = register(); var created = body(add(a, "Counter 1", "A").andExpect(status().isCreated()).andReturn());
    var code = created.get("pairingCode").asText(); assertEquals(11, code.length()); assertEquals('-', code.charAt(5));
    var id = UUID.fromString(created.get("id").asText());
    assertNull(jdbc.queryForObject("select device_key_hash from devices where id=?", String.class, id));
    assertNotEquals(code, jdbc.queryForObject("select pairing_code_hash from devices where id=?", String.class, id));   // only a hash is stored
    var paired = body(pair(code.toLowerCase().replace("-", " ")).andExpect(status().isOk()).andReturn());   // typing style does not matter
    assertTrue(paired.get("deviceKey").asText().startsWith("galla_dev_")); assertEquals("A", paired.get("seriesCode").asText());
    assertEquals(a.outlet().toString(), paired.get("outletId").asText());
    assertNotEquals(paired.get("deviceKey").asText(), jdbc.queryForObject("select device_key_hash from devices where id=?", String.class, id));
    pair(code).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PAIRING_CODE_INVALID"));   // used up
    var list = body(get(a, "/api/v1/devices?outletId=" + a.outlet()).andExpect(status().isOk()).andReturn());
    assertEquals(1, list.size()); assertEquals("ACTIVE", list.get(0).get("status").asText()); assertEquals(1, list.get(0).get("timesPaired").asInt());
    assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='DEVICE_CREATED'", Integer.class, a.tenant()));
    assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='DEVICE_PAIRED'", Integer.class, a.tenant()));
  }
  @Test void aWrongOrExpiredCodeIsRefused() throws Exception {
    var a = register(); var created = body(add(a, "Counter 1", "A").andReturn());
    pair("AAAAA-AAAAA").andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PAIRING_CODE_INVALID"));
    jdbc.update("update devices set pairing_expires_at = now() - interval '1 minute' where id=?", UUID.fromString(created.get("id").asText()));
    pair(created.get("pairingCode").asText()).andExpect(status().isUnprocessableEntity());
    var fresh = body(post(a, "/api/v1/devices/" + created.get("id").asText() + "/pairing-code", Map.of()).andExpect(status().isOk()).andReturn());
    pair(fresh.get("pairingCode").asText()).andExpect(status().isOk());
  }
  @Test void seriesIsOneLetterNotBAndNeverSharedEvenAfterSwitchOff() throws Exception {
    var a = register();
    add(a, "X", "B").andExpect(status().isUnprocessableEntity());
    add(a, "X", "AB").andExpect(status().isUnprocessableEntity());
    add(a, "X", "a").andExpect(status().isUnprocessableEntity());
    add(a, "X", "1").andExpect(status().isUnprocessableEntity());
    var first = id(add(a, "Counter 1", "C").andExpect(status().isCreated()));
    add(a, "Counter 2", "C").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SERIES_TAKEN"));
    revoke(a, first).andExpect(status().isOk());
    add(a, "Counter 2", "C").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SERIES_TAKEN"));
  }
  @Test void heartbeatRecordsStateAndClockSkew() throws Exception {
    var a = register(); var created = body(add(a, "Counter 1", "A").andReturn());
    var key = body(pair(created.get("pairingCode").asText()).andReturn()).get("deviceKey").asText();
    beat(a, key, 3).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE")).andExpect(jsonPath("$.clockSkewSeconds").value(org.hamcrest.Matchers.greaterThan(60)));
    var d = body(get(a, "/api/v1/devices?outletId=" + a.outlet()).andReturn()).get(0);
    assertEquals(3, d.get("pendingCount").asInt()); assertEquals(7, d.get("lastReportedSeq").asInt()); assertEquals("2026-27", d.get("lastReportedFiscalYear").asText()); assertTrue(d.get("online").asBoolean());
  }
  @Test void heartbeatNamesPeopleWhoCanNoLongerSignIn() throws Exception {
    var a = register(); var created = body(add(a, "Counter 1", "A").andReturn());
    var key = body(pair(created.get("pairingCode").asText()).andReturn()).get("deviceKey").asText();
    var cashier = staff(a, "CASHIER");
    beat(a, key, 0).andExpect(status().isOk()).andExpect(jsonPath("$.disabledUserIds").isEmpty());
    jdbc.update("update users set status='DISABLED' where id=?", cashier.user());
    beat(a, key, 0).andExpect(status().isOk()).andExpect(jsonPath("$.disabledUserIds[0]").value(cashier.user().toString()));
  }
  @Test void heartbeatNeedsAValidKeyOfThisRestaurant() throws Exception {
    var a = register(); var b = register();
    var key = body(pair(body(add(a, "Counter 1", "A").andReturn()).get("pairingCode").asText()).andReturn()).get("deviceKey").asText();
    beat(a, null, 0).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("DEVICE_NOT_PAIRED"));
    beat(a, "galla_dev_nonsense", 0).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("DEVICE_NOT_PAIRED"));
    beat(b, key, 0).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("DEVICE_NOT_PAIRED"));   // another restaurant's key
    mvc.perform(MockMvcRequestBuilders.post("/api/v1/sync/heartbeat").header("X-Device-Key", key).contentType(MediaType.APPLICATION_JSON)
        .content(json(Map.of("pendingCount", 0, "clientTime", Instant.now().toString())))).andExpect(status().isUnauthorized());   // sign-in is also needed
  }
  @Test void aSwitchedOffTerminalIsToldSoAndCannotPairAgain() throws Exception {
    var a = register(); var created = body(add(a, "Counter 1", "A").andReturn()); var id = UUID.fromString(created.get("id").asText());
    var key = body(pair(created.get("pairingCode").asText()).andReturn()).get("deviceKey").asText();
    revoke(a, id).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REVOKED"));
    beat(a, key, 0).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("DEVICE_REVOKED"));
    revoke(a, id).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DEVICE_REVOKED"));
    post(a, "/api/v1/devices/" + id + "/pairing-code", Map.of()).andExpect(status().isConflict());
    assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='DEVICE_REVOKED'", Integer.class, a.tenant()));
  }
  @Test void pairingAgainGivesANewKeyAndTheOldOneStopsWorking() throws Exception {
    var a = register(); var created = body(add(a, "Counter 1", "A").andReturn()); var id = created.get("id").asText();
    var k1 = body(pair(created.get("pairingCode").asText()).andReturn()).get("deviceKey").asText();
    var again = body(post(a, "/api/v1/devices/" + id + "/pairing-code", Map.of()).andReturn()).get("pairingCode").asText();
    var k2 = body(pair(again).andExpect(status().isOk()).andReturn()).get("deviceKey").asText();
    assertNotEquals(k1, k2);
    beat(a, k1, 0).andExpect(status().isForbidden()); beat(a, k2, 0).andExpect(status().isOk());
    assertEquals(2, body(get(a, "/api/v1/devices?outletId=" + a.outlet()).andReturn()).get(0).get("timesPaired").asInt());
  }
  @Test void onlyTheOwnerChangesTerminalsAndManagersCanSee() throws Exception {
    var a = register(); var mgr = staff(a, "MANAGER"); var cashier = staff(a, "CASHIER");
    add(mgr, "X", "A").andExpect(status().isForbidden()); add(cashier, "X", "A").andExpect(status().isForbidden());
    var id = id(add(a, "Counter 1", "A").andExpect(status().isCreated()));
    get(mgr, "/api/v1/devices?outletId=" + a.outlet()).andExpect(status().isOk());
    get(cashier, "/api/v1/devices?outletId=" + a.outlet()).andExpect(status().isForbidden());
    revoke(mgr, id).andExpect(status().isForbidden()); post(mgr, "/api/v1/devices/" + id + "/pairing-code", Map.of()).andExpect(status().isForbidden());
  }
  @Test void otherRestaurantsCannotSeeOrTouchMyTerminals() throws Exception {
    var a = register(); var b = register(); var id = id(add(a, "Counter 1", "A"));
    get(b, "/api/v1/devices?outletId=" + a.outlet()).andExpect(status().isNotFound());
    add(b, "Hack", "A").andExpect(status().isCreated());   // same letter in their own outlet is fine
    post(b, "/api/v1/devices", Map.of("outletId", a.outlet(), "name", "Hack", "seriesCode", "D")).andExpect(status().isNotFound());
    revoke(b, id).andExpect(status().isNotFound()); post(b, "/api/v1/devices/" + id + "/pairing-code", Map.of()).andExpect(status().isNotFound());
  }
  @Test void offlineSwitchedOffForTheOutletRefusesNewTerminals() throws Exception {
    var a = register(); jdbc.update("update outlets set offline_enabled=false where id=?", a.outlet());
    add(a, "Counter 1", "A").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OFFLINE_DISABLED"));
  }
}
