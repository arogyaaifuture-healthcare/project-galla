package app.galla;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest @AutoConfigureMockMvc
class PlanSupportStaffTest extends IntegrationBase {
  @Autowired MockMvc mvc; @Autowired ObjectMapper om; @Autowired JdbcTemplate jdbc;
  static final String PW = "correct-horse-1"; static final AtomicInteger N = new AtomicInteger();
  record Acct(String auth, UUID tenant, String email) {}
  String json(Object o) throws Exception { return om.writeValueAsString(o); }
  JsonNode body(MvcResult r) throws Exception { return om.readTree(r.getResponse().getContentAsString()); }

  @BeforeEach void defaults() {
    jdbc.update("update plans set price_monthly=500, price_yearly=5000, active=true where code='STANDARD'");
    dropTestPlans();
    jdbc.update("insert into platform_settings(key,value) values ('upi_vpa','galla@okbank'),('upi_payee_name','Galla Tech') on conflict (key) do update set value=excluded.value");
  }
  @org.junit.jupiter.api.AfterEach void dropTestPlans() {
    jdbc.update("update subscriptions set pending_plan_id=null where pending_plan_id in (select id from plans where code like 'T\\_%')");
    jdbc.update("update subscriptions set plan_id=(select id from plans where code='STANDARD') where plan_id in (select id from plans where code like 'T\\_%')");
    jdbc.update("delete from plans where code like 'T\\_%'");
  }
  Acct register() throws Exception {
    String email = "ps" + N.incrementAndGet() + "@x.io";
    var r = mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("restaurantName", "Spice Hub", "ownerName", "O", "email", email, "password", PW)))).andExpect(status().isOk()).andReturn();
    var b = body(r); return new Acct("Bearer " + b.get("accessToken").asText(), UUID.fromString(b.at("/user/tenantId").asText()), email);
  }
  String adminTok(String email, String pw) throws Exception {
    return "Bearer " + body(mvc.perform(post("/api/v1/platform/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", email, "password", pw)))).andExpect(status().isOk()).andReturn()).get("accessToken").asText();
  }
  String admin() throws Exception { return adminTok("root@galla.test", "super-admin-pass-1"); }
  void call(String url, String auth, Object b, int expected) throws Exception { mvc.perform(post(url).header("Authorization", auth).contentType(MediaType.APPLICATION_JSON).content(json(b))).andExpect(status().is(expected)); }
  String newPlan(String adm, String code, String monthly, int users, Map<String, Integer> roleLimits, int expected) throws Exception {
    var r = mvc.perform(post("/api/v1/platform/plans").header("Authorization", adm).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("code", code, "name", "Plan " + code, "priceMonthly", monthly, "priceYearly", "9000", "trialDays", 30, "maxUsers", users, "maxOutlets", 1, "roleLimits", roleLimits)))).andExpect(status().is(expected)).andReturn();
    return expected == 201 ? body(r).get("id").asText() : null;
  }
  Acct paid() throws Exception {
    var a = register(); String adm = admin();
    jdbc.update("update subscriptions set trial_ends_at = now() - interval '10 days' where tenant_id=?", a.tenant());
    String inv = body(mvc.perform(post("/api/v1/subscription/invoices").header("Authorization", a.auth()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("cycle", "MONTHLY")))).andExpect(status().isOk()).andReturn()).get("id").asText();
    String utr = ("PS" + System.nanoTime()).substring(0, 14);
    call("/api/v1/subscription/invoices/" + inv + "/claim", a.auth(), Map.of("utr", utr), 201);
    String claim = jdbc.queryForObject("select id::text from payment_claims where invoice_id=?::uuid", String.class, inv);
    mvc.perform(post("/api/v1/platform/claims/" + claim + "/confirm").header("Authorization", adm)).andExpect(status().isOk());
    return a;
  }

  // ---------- plans
  @Test void superAdminCreatesPlansWithValidation() throws Exception {
    String adm = admin();
    newPlan(adm, "T_PRO", "1500", 20, Map.of("CASHIER", 5), 201);
    newPlan(adm, "t_pro", "1500", 20, Map.of(), 409);
    newPlan(adm, "bad code!", "1500", 20, Map.of(), 422);
    newPlan(adm, "T_FREE", "0", 20, Map.of(), 422);
    newPlan(adm, "T_X", "12.345", 20, Map.of(), 422);
    mvc.perform(get("/api/v1/platform/plans").header("Authorization", adm)).andExpect(jsonPath("$[?(@.code=='T_PRO')].roleLimits.CASHIER").value(5));
    var a = register(); newPlan(a.auth(), "T_Z", "1", 1, Map.of(), 403);
  }
  @Test void ownerMovesToAnotherPlanAtTheNextInvoiceAndNothingChangesBeforeThat() throws Exception {
    String adm = admin(); String pro = newPlan(adm, "T_PRO", "1500", 20, Map.of(), 201);
    var a = register();
    mvc.perform(get("/api/v1/subscription/plans").header("Authorization", a.auth())).andExpect(jsonPath("$[?(@.name=='Plan T_PRO')]").exists());
    call("/api/v1/subscription/plan", a.auth(), Map.of("planId", pro), 200);
    mvc.perform(get("/api/v1/subscription").header("Authorization", a.auth())).andExpect(jsonPath("$.planName").value("Standard")).andExpect(jsonPath("$.pendingPlanName").value("Plan T_PRO")).andExpect(jsonPath("$.priceMonthly").value("1500.00"));
    jdbc.update("update subscriptions set trial_ends_at = now() - interval '10 days' where tenant_id=?", a.tenant());
    var inv = body(mvc.perform(post("/api/v1/subscription/invoices").header("Authorization", a.auth()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("cycle", "MONTHLY")))).andExpect(status().isOk()).andReturn());
    Assertions.assertEquals("1500.00", inv.get("amount").asText());
    mvc.perform(get("/api/v1/subscription/invoices").header("Authorization", a.auth())).andExpect(jsonPath("$[0].planName").value("Plan T_PRO"));
    call("/api/v1/subscription/invoices/" + inv.get("id").asText() + "/claim", a.auth(), Map.of("utr", "PLANCHG" + N.incrementAndGet() + "REF"), 201);
    call("/api/v1/subscription/plan", a.auth(), Map.of("planId", jdbc.queryForObject("select id::text from plans where code='STANDARD'", String.class)), 409);   // payment waiting: no change now
    String claim = jdbc.queryForObject("select id::text from payment_claims where invoice_id=?::uuid", String.class, inv.get("id").asText());
    mvc.perform(post("/api/v1/platform/claims/" + claim + "/confirm").header("Authorization", adm)).andExpect(status().isOk());
    mvc.perform(get("/api/v1/subscription").header("Authorization", a.auth())).andExpect(jsonPath("$.planName").value("Plan T_PRO")).andExpect(jsonPath("$.pendingPlanName").doesNotExist()).andExpect(jsonPath("$.status").value("ACTIVE"));
  }
  @Test void choosingTheCurrentPlanAgainUndoesTheChoice() throws Exception {
    String pro = newPlan(admin(), "T_PRO", "1500", 20, Map.of(), 201); var a = register();
    call("/api/v1/subscription/plan", a.auth(), Map.of("planId", pro), 200);
    call("/api/v1/subscription/plan", a.auth(), Map.of("planId", jdbc.queryForObject("select id::text from plans where code='STANDARD'", String.class)), 200);
    mvc.perform(get("/api/v1/subscription").header("Authorization", a.auth())).andExpect(jsonPath("$.pendingPlanName").doesNotExist());
  }
  @Test void undoingTheChoiceAlsoDropsAnInvoiceThatWasPricedOnIt() throws Exception {
    String pro = newPlan(admin(), "T_PRO", "1500", 20, Map.of(), 201); var a = register();
    jdbc.update("update subscriptions set trial_ends_at = now() - interval '10 days' where tenant_id=?", a.tenant());
    call("/api/v1/subscription/plan", a.auth(), Map.of("planId", pro), 200);
    call("/api/v1/subscription/invoices", a.auth(), Map.of("cycle", "MONTHLY"), 200);
    mvc.perform(get("/api/v1/subscription").header("Authorization", a.auth())).andExpect(jsonPath("$.openInvoice.amount").value("1500.00"));
    call("/api/v1/subscription/plan", a.auth(), Map.of("planId", jdbc.queryForObject("select id::text from plans where code='STANDARD'", String.class)), 200);
    mvc.perform(get("/api/v1/subscription").header("Authorization", a.auth())).andExpect(jsonPath("$.openInvoice").doesNotExist()).andExpect(jsonPath("$.pendingPlanName").doesNotExist());
    var inv = body(mvc.perform(post("/api/v1/subscription/invoices").header("Authorization", a.auth()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("cycle", "MONTHLY")))).andExpect(status().isOk()).andReturn());
    Assertions.assertEquals("500.00", inv.get("amount").asText());
  }
  @Test void aPlanThatIsTooSmallForWhatTheRestaurantHasIsRefused() throws Exception {
    String adm = admin(); String tiny = newPlan(adm, "T_TINY", "100", 1, Map.of(), 201); var a = register();
    call("/api/v1/users", a.auth(), Map.of("name", "C", "email", "c" + N.incrementAndGet() + "@x.io", "role", "CASHIER", "password", PW), 201);   // 2 active users
    call("/api/v1/subscription/plan", a.auth(), Map.of("planId", tiny), 409);
    mvc.perform(post("/api/v1/subscription/plan").header("Authorization", a.auth()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("planId", tiny)))).andExpect(jsonPath("$.code").value("PLAN_TOO_SMALL"));
  }
  @Test void onlyTheOwnerCanChangePlanAndUnknownOrInactivePlansAreRefused() throws Exception {
    String adm = admin(); String pro = newPlan(adm, "T_PRO", "1500", 20, Map.of(), 201); var a = register();
    call("/api/v1/users", a.auth(), Map.of("name", "M", "email", "m" + N.incrementAndGet() + "@x.io", "role", "MANAGER", "password", PW), 201);
    String mgrEmail = jdbc.queryForObject("select email from users where tenant_id=? and role='MANAGER'", String.class, a.tenant());
    String mgr = "Bearer " + body(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", mgrEmail, "password", PW)))).andReturn()).get("accessToken").asText();
    call("/api/v1/subscription/plan", mgr, Map.of("planId", pro), 403);
    call("/api/v1/subscription/plan", a.auth(), Map.of("planId", UUID.randomUUID().toString()), 404);
    jdbc.update("update plans set active=false where code='T_PRO'");
    call("/api/v1/subscription/plan", a.auth(), Map.of("planId", pro), 404);
  }

  @Test void aPlanTheAdminCreatedCanBeDeletedUnlessBuiltInOrInUse() throws Exception {
    String adm = admin(); String mine = newPlan(adm, "T_SIVA", "700", 5, Map.of(), 201); String busy = newPlan(adm, "T_BUSY", "800", 5, Map.of(), 201); var a = register();
    String std = jdbc.queryForObject("select id::text from plans where code='STANDARD'", String.class);
    mvc.perform(delete("/api/v1/platform/plans/" + std).header("Authorization", adm)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAN_PROTECTED"));
    jdbc.update("update subscriptions set plan_id=?::uuid where tenant_id=?", busy, a.tenant());
    mvc.perform(delete("/api/v1/platform/plans/" + busy).header("Authorization", adm)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAN_IN_USE"));
    mvc.perform(delete("/api/v1/platform/plans/" + UUID.randomUUID()).header("Authorization", adm)).andExpect(status().isNotFound());
    mvc.perform(delete("/api/v1/platform/plans/" + mine).header("Authorization", adm)).andExpect(status().isOk());
    mvc.perform(get("/api/v1/platform/plans").header("Authorization", adm)).andExpect(jsonPath("$[?(@.code=='T_SIVA')]").doesNotExist()).andExpect(jsonPath("$[?(@.code=='STANDARD')]").exists());
    mvc.perform(delete("/api/v1/platform/plans/" + mine).header("Authorization", adm)).andExpect(status().isNotFound());
  }

  // ---------- support access
  @Test void supportCanSeeARestaurantOnlyWhileTheOwnerAllowsItAndEveryLookIsLogged() throws Exception {
    var a = register(); String adm = admin();
    mvc.perform(get("/api/v1/platform/support/tenants/" + a.tenant()).header("Authorization", adm)).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NO_SUPPORT_GRANT"));
    var g = body(mvc.perform(post("/api/v1/support-access").header("Authorization", a.auth()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("hours", 2)))).andExpect(status().isCreated()).andReturn());
    mvc.perform(get("/api/v1/platform/support/tenants").header("Authorization", adm)).andExpect(jsonPath("$[?(@.tenantId=='" + a.tenant() + "')]").exists());
    var view = mvc.perform(get("/api/v1/platform/support/tenants/" + a.tenant()).header("Authorization", adm)).andExpect(status().isOk())
        .andExpect(jsonPath("$.subscription.status").value("TRIALING")).andExpect(jsonPath("$.staff", hasSize(1))).andExpect(jsonPath("$.outlets", hasSize(1))).andReturn().getResponse().getContentAsString();
    Assertions.assertFalse(view.toLowerCase().contains("password"), "no credentials in the support view");
    mvc.perform(get("/api/v1/audit").header("Authorization", a.auth())).andExpect(jsonPath("$[?(@.action=='SUPPORT_VIEWED')]").exists()).andExpect(jsonPath("$[?(@.action=='SUPPORT_ACCESS_GRANTED')]").exists());
    mvc.perform(delete("/api/v1/support-access/" + g.get("id").asText()).header("Authorization", a.auth())).andExpect(status().isOk());
    mvc.perform(get("/api/v1/platform/support/tenants/" + a.tenant()).header("Authorization", adm)).andExpect(status().isForbidden());
    mvc.perform(delete("/api/v1/support-access/" + g.get("id").asText()).header("Authorization", a.auth())).andExpect(status().isNotFound());   // already ended
  }
  @Test void grantsExpireAndOneRestaurantCannotEndAnothersGrant() throws Exception {
    var a = register(); var b = register(); String adm = admin();
    var g = body(mvc.perform(post("/api/v1/support-access").header("Authorization", a.auth()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("hours", 1)))).andExpect(status().isCreated()).andReturn());
    mvc.perform(delete("/api/v1/support-access/" + g.get("id").asText()).header("Authorization", b.auth())).andExpect(status().isNotFound());
    mvc.perform(get("/api/v1/support-access").header("Authorization", b.auth())).andExpect(jsonPath("$", hasSize(0)));
    jdbc.update("update support_access_grants set expires_at = now() - interval '1 minute' where tenant_id=?", a.tenant());
    mvc.perform(get("/api/v1/platform/support/tenants/" + a.tenant()).header("Authorization", adm)).andExpect(status().isForbidden());
    mvc.perform(get("/api/v1/support-access").header("Authorization", a.auth())).andExpect(jsonPath("$", hasSize(0)));
  }
  @Test void grantLengthAndRolesAreChecked() throws Exception {
    var a = register();
    call("/api/v1/support-access", a.auth(), Map.of("hours", 0), 422); call("/api/v1/support-access", a.auth(), Map.of("hours", 169), 422);
    call("/api/v1/users", a.auth(), Map.of("name", "K", "email", "k" + N.incrementAndGet() + "@x.io", "role", "KITCHEN", "password", PW), 201);
    String email = jdbc.queryForObject("select email from users where tenant_id=? and role='KITCHEN'", String.class, a.tenant());
    String kitchen = "Bearer " + body(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", email, "password", PW)))).andReturn()).get("accessToken").asText();
    call("/api/v1/support-access", kitchen, Map.of("hours", 1), 403);
    mvc.perform(get("/api/v1/platform/support/tenants").header("Authorization", a.auth())).andExpect(status().isForbidden());   // restaurant tokens cannot use the platform side
  }

  // ---------- platform staff
  @Test void superAdminAddsSupportStaffWhoCanViewButNotAdminister() throws Exception {
    String adm = admin(); String email = "support" + N.incrementAndGet() + "@galla.test";
    call("/api/v1/platform/users", adm, Map.of("email", email, "name", "Sam Support", "role", "SUPPORT", "password", "support-password-1"), 201);
    call("/api/v1/platform/users", adm, Map.of("email", email.toUpperCase(), "name", "Dup", "role", "SUPPORT", "password", "support-password-1"), 409);
    call("/api/v1/platform/users", adm, Map.of("email", "x" + email, "name", "Short", "role", "SUPPORT", "password", "short"), 422);
    call("/api/v1/platform/users", adm, Map.of("email", "y" + email, "name", "Role", "role", "OWNER", "password", "support-password-1"), 422);
    String sup = adminTok(email, "support-password-1");
    var a = register(); call("/api/v1/support-access", a.auth(), Map.of("hours", 1), 201);
    mvc.perform(get("/api/v1/platform/support/tenants/" + a.tenant()).header("Authorization", sup)).andExpect(status().isOk());
    mvc.perform(get("/api/v1/platform/users").header("Authorization", sup)).andExpect(status().isForbidden());
    call("/api/v1/platform/tenants/" + a.tenant() + "/suspend", sup, Map.of("reason", "not allowed"), 403);
    mvc.perform(get("/api/v1/platform/plans").header("Authorization", sup)).andExpect(status().isForbidden());
  }
  @Test void disablingPlatformStaffWorksButNotYourselfOrTheLastSuperAdmin() throws Exception {
    String adm = admin(); String email = "disable" + N.incrementAndGet() + "@galla.test";
    call("/api/v1/platform/users", adm, Map.of("email", email, "name", "Temp", "role", "SUPPORT", "password", "support-password-1"), 201);
    var users = body(mvc.perform(get("/api/v1/platform/users").header("Authorization", adm)).andExpect(status().isOk()).andReturn());
    String id = null, rootId = null; for (var u : users) { if (u.get("email").asText().equals(email)) id = u.get("id").asText(); if (u.get("email").asText().equals("root@galla.test")) rootId = u.get("id").asText(); }
    mvc.perform(patch("/api/v1/platform/users/" + id).header("Authorization", adm).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("active", false)))).andExpect(status().isOk());
    mvc.perform(post("/api/v1/platform/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", email, "password", "support-password-1")))).andExpect(status().isForbidden());
    mvc.perform(patch("/api/v1/platform/users/" + rootId).header("Authorization", adm).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("active", false)))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CANNOT_DISABLE_SELF"));
    mvc.perform(patch("/api/v1/platform/users/" + id).header("Authorization", adm).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("active", true)))).andExpect(status().isOk());
    mvc.perform(post("/api/v1/platform/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", email, "password", "support-password-1")))).andExpect(status().isOk());
  }
}
