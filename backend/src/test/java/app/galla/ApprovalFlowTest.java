package app.galla;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** A restaurant that registers itself waits for the super admin; approval (with or without a free trial) opens the account; quarterly is a billing cycle. */
@SpringBootTest @AutoConfigureMockMvc
class ApprovalFlowTest extends IntegrationBase {
  @Autowired MockMvc mvc; @Autowired ObjectMapper om; @Autowired JdbcTemplate jdbc;
  static final String PW = "correct-horse-1"; static final AtomicInteger N = new AtomicInteger();
  String json(Object o) throws Exception { return om.writeValueAsString(o); }
  JsonNode body(MvcResult r) throws Exception { return om.readTree(r.getResponse().getContentAsString()); }

  @BeforeEach void approvalOn() {
    jdbc.update("insert into platform_settings(key,value) values ('registration_requires_approval','true') on conflict (key) do update set value='true'");
    jdbc.update("update plans set price_monthly=1000, price_quarterly=2500, price_yearly=4999 where code='STANDARD'");
  }
  @AfterEach void approvalOff() { jdbc.update("update platform_settings set value='false' where key='registration_requires_approval'"); }

  String admin() throws Exception {
    return "Bearer " + body(mvc.perform(post("/api/v1/platform/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", "root@galla.test", "password", "super-admin-pass-1")))).andExpect(status().isOk()).andReturn()).get("accessToken").asText();
  }
  String request(String email) throws Exception {
    var r = mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("restaurantName", "Pending Place", "ownerName", "Pia", "email", email, "password", PW)))).andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("PENDING_APPROVAL")).andExpect(jsonPath("$.accessToken").doesNotExist()).andReturn();
    assertNull(r.getResponse().getHeader("Set-Cookie"), "no session is started for a pending request");
    return jdbc.queryForObject("select tenant_id::text from users where email=?", String.class, email);
  }
  int mails(String tenant, String template) { return jdbc.queryForObject("select count(*) from notification_outbox where tenant_id=?::uuid and template_code=?", Integer.class, tenant, template); }
  void login(String email, int expected, String code) throws Exception {
    var a = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", email, "password", PW)))).andExpect(status().is(expected));
    if (code != null) a.andExpect(jsonPath("$.code").value(code));
  }

  @Test void pendingRestaurantCannotSignInAndEveryoneIsNotified() throws Exception {
    String email = "pend" + N.incrementAndGet() + "@x.io"; String tenant = request(email);
    assertEquals("PENDING_APPROVAL", jdbc.queryForObject("select status from tenants where id=?::uuid", String.class, tenant));
    assertEquals(0, jdbc.queryForObject("select count(*) from subscriptions where tenant_id=?::uuid", Integer.class, tenant), "no trial before approval");
    login(email, 403, "ACCOUNT_PENDING_APPROVAL");
    assertEquals(1, mails(tenant, "REGISTRATION_RECEIVED"));
    assertTrue(mails(tenant, "REGISTRATION_ADMIN_ALERT") >= 1, "every active super admin is told");
    assertEquals(1, jdbc.queryForObject("select count(*) from notification_outbox where tenant_id=?::uuid and template_code='REGISTRATION_ADMIN_ALERT' and recipient='root@galla.test'", Integer.class, tenant));
    mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", email, "password", "wrong-password-9")))).andExpect(status().isUnauthorized());
    var pending = body(mvc.perform(get("/api/v1/platform/tenants?status=PENDING_APPROVAL").header("Authorization", admin())).andExpect(status().isOk()).andReturn());
    assertTrue(StreamSupportHelper.anyMatch(pending, tenant));
    assertTrue(body(mvc.perform(get("/api/v1/platform/dashboard").header("Authorization", admin())).andReturn()).get("pendingApproval").asInt() >= 1);
  }

  @Test void approvalWithTrialOpensTheAccountAndSendsTheMail() throws Exception {
    String email = "appr" + N.incrementAndGet() + "@x.io"; String tenant = request(email);
    mvc.perform(post("/api/v1/platform/tenants/" + tenant + "/approve").header("Authorization", admin()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("startTrial", true)))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("TRIALING"));
    assertEquals(1, mails(tenant, "REGISTRATION_APPROVED"));
    var token = body(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", email, "password", PW)))).andExpect(status().isOk()).andReturn()).get("accessToken").asText();
    mvc.perform(get("/api/v1/subscription").header("Authorization", "Bearer " + token)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("TRIALING")).andExpect(jsonPath("$.priceQuarterly").value(2500));
    mvc.perform(get("/api/v1/outlets").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
    assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=?::uuid and action='TENANT_APPROVED'", Integer.class, tenant));
    mvc.perform(post("/api/v1/platform/tenants/" + tenant + "/approve").header("Authorization", admin()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("startTrial", true)))).andExpect(status().isConflict());
  }

  @Test void approvalWithoutTrialKeepsTheRestaurantLockedUntilItPays() throws Exception {
    String email = "notrial" + N.incrementAndGet() + "@x.io"; String tenant = request(email);
    mvc.perform(post("/api/v1/platform/tenants/" + tenant + "/approve").header("Authorization", admin()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("startTrial", false, "note", "Pia has paid separately")))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUSPENDED"));
    var token = "Bearer " + body(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", email, "password", PW)))).andExpect(status().isOk()).andReturn()).get("accessToken").asText();
    mvc.perform(get("/api/v1/outlets").header("Authorization", token)).andExpect(status().isPaymentRequired());
    mvc.perform(get("/api/v1/subscription").header("Authorization", token)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUSPENDED"));
    // choose quarterly and pay: the invoice is for 2500 + tax and covers three months
    var inv = body(mvc.perform(post("/api/v1/subscription/invoices").header("Authorization", token).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("cycle", "QUARTERLY")))).andExpect(status().isOk()).andReturn());
    assertTrue(new java.math.BigDecimal(inv.get("amount").asText()).compareTo(new java.math.BigDecimal("2500")) >= 0);
    String utr = "UTR" + String.format("%012d", N.incrementAndGet()).substring(0, 12);
    mvc.perform(post("/api/v1/subscription/invoices/" + inv.get("id").asText() + "/claim").header("Authorization", token).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("utr", utr)))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));
    String claim = jdbc.queryForObject("select id::text from payment_claims where utr=?", String.class, utr.toUpperCase());
    mvc.perform(post("/api/v1/platform/claims/" + claim + "/confirm").header("Authorization", admin())).andExpect(status().isOk());
    mvc.perform(get("/api/v1/outlets").header("Authorization", token)).andExpect(status().isOk());
    var months = jdbc.queryForObject("select extract(month from age(current_period_end, current_period_start))::int from subscriptions where tenant_id=?::uuid", Integer.class, tenant);
    assertEquals(3, months, "a quarterly payment buys three months");
    assertEquals("QUARTERLY", jdbc.queryForObject("select billing_cycle from subscriptions where tenant_id=?::uuid", String.class, tenant));
  }

  @Test void rejectionBlocksSignInAndExplainsWhy() throws Exception {
    String email = "rej" + N.incrementAndGet() + "@x.io"; String tenant = request(email);
    mvc.perform(post("/api/v1/platform/tenants/" + tenant + "/reject").header("Authorization", admin()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("reason", "xx")))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("The rejection reason must be at least 10 characters"));
    mvc.perform(post("/api/v1/platform/tenants/" + tenant + "/reject").header("Authorization", admin()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("reason", "Could not verify the restaurant")))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));
    login(email, 403, "ACCOUNT_REJECTED");
    assertEquals(1, mails(tenant, "REGISTRATION_REJECTED"));
    assertEquals("Could not verify the restaurant", jdbc.queryForObject("select payload->>'reason' from notification_outbox where tenant_id=?::uuid and template_code='REGISTRATION_REJECTED'", String.class, tenant));
    mvc.perform(post("/api/v1/platform/tenants/" + tenant + "/reject").header("Authorization", admin()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("reason", "again please")))).andExpect(status().isConflict());
  }

  @Test void onlyThePlatformAdminCanDecideAndUnknownRestaurantsAre404() throws Exception {
    mvc.perform(post("/api/v1/platform/tenants/" + UUID.randomUUID() + "/approve").header("Authorization", admin()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("startTrial", true)))).andExpect(status().isNotFound());
    mvc.perform(post("/api/v1/platform/tenants/" + UUID.randomUUID() + "/approve").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("startTrial", true)))).andExpect(status().isUnauthorized());
  }

  @Test void theSuperAdminCanTurnApprovalOffAndNewRestaurantsStartAtOnce() throws Exception {
    mvc.perform(put("/api/v1/platform/settings").header("Authorization", admin()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("registration_requires_approval", "false")))).andExpect(status().isOk());
    mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("restaurantName", "Open Door", "ownerName", "Ola", "email", "open" + N.incrementAndGet() + "@x.io", "password", PW)))).andExpect(status().isOk()).andExpect(jsonPath("$.accessToken").exists());
    mvc.perform(put("/api/v1/platform/settings").header("Authorization", admin()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("registration_requires_approval", "maybe")))).andExpect(status().isBadRequest());
  }

  @Test void quarterlyPriceIsPartOfPlansAndValidated() throws Exception {
    var plans = body(mvc.perform(get("/api/v1/platform/plans").header("Authorization", admin())).andExpect(status().isOk()).andReturn());
    JsonNode std = null; for (var p : plans) if ("STANDARD".equals(p.get("code").asText())) std = p;
    assertNotNull(std); assertEquals("2500.00", std.get("priceQuarterly").asText());
    String id = std.get("id").asText();
    mvc.perform(patch("/api/v1/platform/plans/" + id).header("Authorization", admin()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("priceQuarterly", "abc")))).andExpect(status().isBadRequest());
    mvc.perform(patch("/api/v1/platform/plans/" + id).header("Authorization", admin()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("priceQuarterly", "2700")))).andExpect(status().isOk()).andExpect(jsonPath("$.priceQuarterly").value(2700));
    mvc.perform(post("/api/v1/subscription/invoices").header("Authorization", "Bearer x").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("cycle", "WEEKLY")))).andExpect(status().isUnauthorized());
  }

  /** Small helper so the test stays free of stream boilerplate. */
  static final class StreamSupportHelper {
    static boolean anyMatch(JsonNode array, String tenantId) { for (var n : array) if (tenantId.equals(n.get("tenantId").asText())) return true; return false; }
  }
}
