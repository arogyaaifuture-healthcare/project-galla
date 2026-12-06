package app.galla;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Phase 1S: onboarding, restaurant detail/users/plan actions, manual invoices and payments, feature flags, the subscription guard annotations. */
@SpringBootTest @AutoConfigureMockMvc
class PlatformTenantOpsTest extends IntegrationBase {
  @Autowired MockMvc mvc; @Autowired ObjectMapper om; @Autowired JdbcTemplate jdbc;
  static final AtomicInteger N = new AtomicInteger();
  String json(Object o) throws Exception { return om.writeValueAsString(o); }
  JsonNode body(MvcResult r) throws Exception { return om.readTree(r.getResponse().getContentAsString()); }

  @BeforeEach void defaults() {
    jdbc.update("update plans set price_monthly=500, price_yearly=5000 where code='STANDARD'");
    jdbc.update("update platform_settings set value='LOCKED' where key='expired_access_mode'");
  }
  String admin() throws Exception {
    return "Bearer " + body(mvc.perform(post("/api/v1/platform/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", "root@galla.test", "password", "super-admin-pass-1")))).andExpect(status().isOk()).andReturn()).get("accessToken").asText();
  }
  MockHttpServletRequestBuilder j(MockHttpServletRequestBuilder b, String auth, Object o) throws Exception { return b.header("Authorization", auth).contentType(MediaType.APPLICATION_JSON).content(json(o)); }
  record Onb(UUID tenant, String email, String temp) {}
  Onb onboard(String adm) throws Exception { return onboard(adm, null); }
  Onb onboard(String adm, String planId) throws Exception {
    String email = "ob" + N.incrementAndGet() + System.nanoTime() % 100000 + "@x.io";
    var b = body(mvc.perform(j(post("/api/v1/platform/tenants"), adm, planId == null ? Map.of("restaurantName", "Onboarded Cafe", "ownerName", "Asha", "ownerEmail", email, "ownerPhone", "9876543210") : Map.of("restaurantName", "Onboarded Cafe", "ownerName", "Asha", "ownerEmail", email, "ownerPhone", "9876543210", "planId", planId))).andExpect(status().isCreated()).andReturn());
    return new Onb(UUID.fromString(b.get("tenantId").asText()), email, b.get("temporaryPassword").asText());
  }
  JsonNode login(String email, String pw) throws Exception {
    return body(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", email, "password", pw)))).andExpect(status().isOk()).andReturn());
  }
  MockHttpServletRequestBuilder anon(String email, String pw) throws Exception { return post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", email, "password", pw))); }
  /** Signs in with the temporary password, sets a real one, and returns a working Authorization header. */
  String ready(Onb o) throws Exception {
    var l = body(mvc.perform(j(post("/api/v1/auth/change-password"), bearer(login(o.email(), o.temp())), Map.of("currentPassword", o.temp(), "newPassword", "a-brand-new-pass-1"))).andExpect(status().isOk()).andReturn());
    return "Bearer " + l.get("accessToken").asText();
  }
  String bearer(JsonNode l) { return "Bearer " + l.get("accessToken").asText(); }

  // ---------- onboarding
  @Test void onboardingCreatesATrialingRestaurantWhoMustChangeTheTemporaryPassword() throws Exception {
    String adm = admin(); var o = onboard(adm);
    assertEquals(14, o.temp().length());
    assertEquals("1", jdbc.queryForObject("select count(*)::text from outlets where tenant_id=?", String.class, o.tenant()));
    assertEquals("TRIALING", jdbc.queryForObject("select status from subscriptions where tenant_id=?", String.class, o.tenant()));
    assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='TENANT_CREATED'", Integer.class, o.tenant()));
    assertEquals(1, jdbc.queryForObject("select count(*) from notification_outbox where tenant_id=? and template_code='TENANT_WELCOME'", Integer.class, o.tenant()));
    var l = login(o.email(), o.temp()); String auth = bearer(l);
    assertTrue(l.at("/user/mustChangePassword").asBoolean());
    // the server enforces the change: everything but auth is refused until it is done
    mvc.perform(get("/api/v1/outlets").header("Authorization", auth)).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));
    mvc.perform(j(post("/api/v1/auth/change-password"), auth, Map.of("currentPassword", "wrong-wrong-1", "newPassword", "a-brand-new-pass-1"))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("INVALID_CURRENT_PASSWORD"));
    mvc.perform(j(post("/api/v1/auth/change-password"), auth, Map.of("currentPassword", o.temp(), "newPassword", o.temp()))).andExpect(status().isUnprocessableEntity());
    mvc.perform(j(post("/api/v1/auth/change-password"), auth, Map.of("currentPassword", o.temp(), "newPassword", "short"))).andExpect(status().isUnprocessableEntity());
    var changed = body(mvc.perform(j(post("/api/v1/auth/change-password"), auth, Map.of("currentPassword", o.temp(), "newPassword", "a-brand-new-pass-1"))).andExpect(status().isOk()).andReturn());
    assertFalse(changed.at("/user/mustChangePassword").asBoolean());
    mvc.perform(get("/api/v1/outlets").header("Authorization", "Bearer " + changed.get("accessToken").asText())).andExpect(status().isOk());
    mvc.perform(anon(o.email(), o.temp())).andExpect(status().isUnauthorized()); // the temporary password is dead
  }
  @Test void onboardingRejectsDuplicatesBadInputAndNonAdmins() throws Exception {
    String adm = admin(); var o = onboard(adm);
    mvc.perform(j(post("/api/v1/platform/tenants"), adm, Map.of("restaurantName", "Again", "ownerName", "X", "ownerEmail", o.email()))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EMAIL_TAKEN"));
    mvc.perform(j(post("/api/v1/platform/tenants"), adm, Map.of("restaurantName", "", "ownerName", "X", "ownerEmail", "not-an-email"))).andExpect(status().isUnprocessableEntity());
    mvc.perform(j(post("/api/v1/platform/tenants"), adm, Map.of("restaurantName", "Z", "ownerName", "X", "ownerEmail", "tz" + System.nanoTime() + "@x.io", "timezone", "Mars/Base"))).andExpect(status().isUnprocessableEntity());
    mvc.perform(j(post("/api/v1/platform/tenants"), adm, Map.of("restaurantName", "Z", "ownerName", "X", "ownerEmail", "pl" + System.nanoTime() + "@x.io", "planId", UUID.randomUUID().toString()))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PLAN_NOT_AVAILABLE"));
    mvc.perform(j(post("/api/v1/platform/tenants"), "Bearer " + login(o.email(), o.temp()).get("accessToken").asText(), Map.of("restaurantName", "Z", "ownerName", "X", "ownerEmail", "q@x.io"))).andExpect(status().isForbidden());
    mvc.perform(post("/api/v1/platform/tenants")).andExpect(status().isUnauthorized());
  }

  // ---------- detail, users, plan actions
  @Test void detailShowsSubscriptionUsageAndOutlets() throws Exception {
    String adm = admin(); var o = onboard(adm);
    mvc.perform(get("/api/v1/platform/tenants/" + o.tenant()).header("Authorization", adm)).andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Onboarded Cafe")).andExpect(jsonPath("$.subscription.effectiveStatus").value("TRIALING")).andExpect(jsonPath("$.usage.usersActive").value(1))
        .andExpect(jsonPath("$.usage.byRole.OWNER").value(1)).andExpect(jsonPath("$.outlets.length()").value(1)).andExpect(jsonPath("$.contactEmail").value(o.email()));
    mvc.perform(get("/api/v1/platform/tenants/" + UUID.randomUUID()).header("Authorization", adm)).andExpect(status().isNotFound());
    mvc.perform(get("/api/v1/platform/tenants/" + o.tenant() + "/users").header("Authorization", adm)).andExpect(jsonPath("$[0].email").value(o.email())).andExpect(jsonPath("$[0].role").value("OWNER"));
  }
  @Test void usersCanBeDisabledEnabledAndResetButTheLastOwnerIsProtected() throws Exception {
    String adm = admin(); var o = onboard(adm);
    String ownerId = jdbc.queryForObject("select id::text from users where email=?", String.class, o.email());
    String base = "/api/v1/platform/tenants/" + o.tenant() + "/users/";
    mvc.perform(j(post(base + ownerId + "/disable"), adm, Map.of("reason", "x"))).andExpect(status().isUnprocessableEntity());       // reason too short
    mvc.perform(j(post(base + ownerId + "/disable"), adm, Map.of("reason", "closing down"))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LAST_OWNER"));
    // second user: a manager created by the (password-changed) owner
    String oa = ready(o);
    String mgrEmail = "mgr" + System.nanoTime() + "@x.io";
    var mgr = body(mvc.perform(j(post("/api/v1/users"), oa, Map.of("name", "Mgr", "email", mgrEmail, "role", "MANAGER", "password", "manager-pass-12"))).andExpect(status().isCreated()).andReturn());
    String mgrAuth = bearer(login(mgrEmail, "manager-pass-12"));
    mvc.perform(get("/api/v1/outlets").header("Authorization", mgrAuth)).andExpect(status().isOk());
    mvc.perform(j(post(base + mgr.get("id").asText() + "/disable"), adm, Map.of("reason", "left the company"))).andExpect(status().isOk());
    mvc.perform(get("/api/v1/outlets").header("Authorization", mgrAuth)).andExpect(status().isUnauthorized());                          // live token is dead at once
    mvc.perform(anon(mgrEmail, "manager-pass-12")).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
    assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='USER_DISABLED' and reason='left the company'", Integer.class, o.tenant()));
    mvc.perform(j(post(base + mgr.get("id").asText() + "/enable"), adm, Map.of("reason", "returned"))).andExpect(status().isOk());
    var reset = body(mvc.perform(j(post(base + mgr.get("id").asText() + "/reset-password"), adm, Map.of("reason", "forgot password"))).andExpect(status().isOk()).andReturn());
    String temp = reset.get("temporaryPassword").asText(); assertEquals(14, temp.length());
    assertTrue(login(mgrEmail, temp).at("/user/mustChangePassword").asBoolean());
    mvc.perform(j(post(base + UUID.randomUUID() + "/enable"), adm, Map.of("reason", "nobody"))).andExpect(status().isNotFound());
  }
  @Test void enablingAUserRechecksPlanLimits() throws Exception {
    String adm = admin();
    var plan = body(mvc.perform(j(post("/api/v1/platform/plans"), adm, Map.of("code", "TWO" + System.nanoTime() % 1000000, "name", "Two Seats", "priceMonthly", "100", "priceYearly", "1000", "trialDays", 5, "maxUsers", 2, "maxOutlets", 1))).andExpect(status().isCreated()).andReturn());
    var o = onboard(adm, plan.get("id").asText()); String oa = ready(o);
    String e1 = "cap1" + System.nanoTime() + "@x.io", e2 = "cap2" + System.nanoTime() + "@x.io";
    var u1 = body(mvc.perform(j(post("/api/v1/users"), oa, Map.of("name", "C1", "email", e1, "role", "CASHIER", "password", "cashier-pass-12"))).andExpect(status().isCreated()).andReturn());
    mvc.perform(j(post("/api/v1/users"), oa, Map.of("name", "C2", "email", e2, "role", "CASHIER", "password", "cashier-pass-12"))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAN_LIMIT_USERS"));
    String base = "/api/v1/platform/tenants/" + o.tenant() + "/users/" + u1.get("id").asText();
    mvc.perform(j(post(base + "/disable"), adm, Map.of("reason", "temporary"))).andExpect(status().isOk());
    mvc.perform(j(post("/api/v1/users"), oa, Map.of("name", "C2", "email", e2, "role", "CASHIER", "password", "cashier-pass-12"))).andExpect(status().isCreated()); // takes the freed seat
    mvc.perform(j(post(base + "/enable"), adm, Map.of("reason", "back again"))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAN_LIMIT_USERS"));
  }
  @Test void planGraceCancelAndRestartAreAuditedAndValidated() throws Exception {
    String adm = admin(); var o = onboard(adm); String t = "/api/v1/platform/tenants/" + o.tenant() + "/subscription/";
    var plans = body(mvc.perform(get("/api/v1/platform/plans").header("Authorization", adm)).andReturn());
    String code = "OPS" + System.nanoTime() % 1000000;
    var np = body(mvc.perform(j(post("/api/v1/platform/plans"), adm, Map.of("code", code, "name", "Ops Plan", "priceMonthly", "900", "priceYearly", "9000", "trialDays", 30, "maxUsers", 10, "maxOutlets", 2, "roleLimits", Map.of("CASHIER", 3), "features", Map.of("inventory", true)))).andExpect(status().isCreated()).andReturn());
    assertTrue(plans.isArray());
    String planId = np.get("id").asText();
    mvc.perform(j(post(t + "change-plan"), adm, Map.of("planId", planId, "immediate", true, "reason", "upgrade agreed"))).andExpect(status().isOk());
    assertEquals(planId, jdbc.queryForObject("select plan_id::text from subscriptions where tenant_id=?", String.class, o.tenant()));
    mvc.perform(j(post(t + "change-plan"), adm, Map.of("planId", UUID.randomUUID().toString(), "immediate", true, "reason", "nonexistent"))).andExpect(status().isNotFound());
    mvc.perform(j(post(t + "grace"), adm, Map.of("days", 61, "reason", "too long"))).andExpect(status().isUnprocessableEntity());
    mvc.perform(j(post(t + "grace"), adm, Map.of("days", 14, "reason", "festival month"))).andExpect(status().isOk());
    assertEquals(14, jdbc.queryForObject("select grace_days from subscriptions where tenant_id=?", Integer.class, o.tenant()));
    mvc.perform(j(post(t + "restart"), adm, Map.of("reason", "not cancelled"))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_CANCELLED"));
    mvc.perform(j(post(t + "cancel"), adm, Map.of("reason", "asked to close"))).andExpect(status().isOk());
    assertEquals("CANCELLED", jdbc.queryForObject("select status from subscriptions where tenant_id=?", String.class, o.tenant()));
    mvc.perform(j(post(t + "restart"), adm, Map.of("reason", "changed mind"))).andExpect(status().isOk());
    assertEquals("TRIALING", jdbc.queryForObject("select status from subscriptions where tenant_id=?", String.class, o.tenant()));
    for (String a : new String[] {"PLAN_CHANGED", "GRACE_CHANGED", "SUBSCRIPTION_CANCELLED", "SUBSCRIPTION_RESTARTED"})
      assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action=?", Integer.class, o.tenant(), a), a);
  }

  // ---------- invoices and manual payments
  @Test void platformPlanChangeRequiresResolvingAnUnpaidInvoice() throws Exception {
    String adm = admin(); var o = onboard(adm); String auth = ready(o);
    String code = "OPS" + System.nanoTime() % 1000000;
    var target = body(mvc.perform(j(post("/api/v1/platform/plans"), adm, Map.of("code", code, "name", "Other Plan", "priceMonthly", "900", "priceYearly", "9000", "trialDays", 30, "maxUsers", 10, "maxOutlets", 2))).andExpect(status().isCreated()).andReturn());
    var inv = body(mvc.perform(post("/api/v1/subscription/invoices").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON).content("{\"cycle\":\"MONTHLY\"}")).andExpect(status().isOk()).andReturn());
    String invoiceId = inv.get("id").asText();
    String change = "/api/v1/platform/tenants/" + o.tenant() + "/subscription/change-plan";
    var request = Map.of("planId", target.get("id").asText(), "immediate", false, "reason", "upgrade agreed");
    String currentPlan = jdbc.queryForObject("select plan_id::text from subscriptions where tenant_id=?", String.class, o.tenant());
    mvc.perform(j(post(change), adm, Map.of("planId", currentPlan, "immediate", false, "reason", "keep current plan"))).andExpect(status().isOk());
    mvc.perform(j(post(change), adm, request)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OPEN_INVOICE"));
    mvc.perform(j(post(change), adm, Map.of("planId", target.get("id").asText(), "immediate", true, "reason", "upgrade agreed"))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OPEN_INVOICE"));
    assertEquals("DUE", jdbc.queryForObject("select status from subscription_invoices where id=?::uuid", String.class, invoiceId));
    mvc.perform(j(post("/api/v1/subscription/invoices/" + invoiceId + "/claim"), auth, Map.of("utr", "876543210981"))).andExpect(status().isCreated());
    mvc.perform(j(post(change), adm, request)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OPEN_INVOICE"));
    mvc.perform(j(post("/api/v1/platform/invoices/" + invoiceId + "/void"), adm, Map.of("reason", "plan change"))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CLAIM_PENDING"));
    String claimId = jdbc.queryForObject("select id::text from payment_claims where invoice_id=?::uuid", String.class, invoiceId);
    mvc.perform(j(post("/api/v1/platform/claims/" + claimId + "/reject"), adm, Map.of("reason", "Payment not received"))).andExpect(status().isOk());
    mvc.perform(j(post("/api/v1/platform/invoices/" + invoiceId + "/void"), adm, Map.of("reason", "plan change"))).andExpect(status().isOk());
    mvc.perform(j(post(change), adm, request)).andExpect(status().isOk());
  }
  @Test void payingJustAfterTheTrialEndedStillInsideGraceCoversFromTheTrialEnd() throws Exception {
    String adm = admin(); var o = onboard(adm); String auth = ready(o);
    jdbc.update("update subscriptions set trial_ends_at = now() - interval '1 day' where tenant_id=?", o.tenant());
    var trialEnd = jdbc.queryForObject("select trial_ends_at from subscriptions where tenant_id=?", java.sql.Timestamp.class, o.tenant()).toInstant();
    mvc.perform(get("/api/v1/subscription").header("Authorization", auth)).andExpect(jsonPath("$.status").value("PAST_DUE"));
    var inv = body(mvc.perform(post("/api/v1/subscription/invoices").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON).content("{\"cycle\":\"MONTHLY\"}")).andExpect(status().isOk()).andReturn());
    assertEquals(trialEnd, java.time.Instant.parse(inv.get("periodStart").asText()));                                 // no gap and no free days
    assertEquals(trialEnd.atZone(java.time.ZoneOffset.UTC).plusMonths(1).toInstant(), java.time.Instant.parse(inv.get("periodEnd").asText()));
    mvc.perform(j(post("/api/v1/platform/invoices/" + inv.get("id").asText() + "/payments"), adm, Map.of("method", "UPI", "amount", inv.get("amount").asText(), "receivedAt", java.time.Instant.now().toString())).header("Idempotency-Key", "pay-grace-after-trial")).andExpect(status().isCreated());
    mvc.perform(get("/api/v1/subscription").header("Authorization", auth)).andExpect(jsonPath("$.status").value("ACTIVE"));
    assertEquals(trialEnd.atZone(java.time.ZoneOffset.UTC).plusMonths(1).toInstant(), jdbc.queryForObject("select current_period_end from subscriptions where tenant_id=?", java.sql.Timestamp.class, o.tenant()).toInstant());
  }
  @Test void manualInvoiceThenRecordedPaymentActivatesTheRestaurantAndIsIdempotent() throws Exception {
    String adm = admin(); var o = onboard(adm);
    jdbc.update("update subscriptions set trial_ends_at = now() - interval '10 days' where tenant_id=?", o.tenant());
    String auth = ready(o);
    mvc.perform(get("/api/v1/outlets").header("Authorization", auth)).andExpect(status().isPaymentRequired());                        // locked after trial
    var inv = body(mvc.perform(j(post("/api/v1/platform/tenants/" + o.tenant() + "/invoices"), adm, Map.of("cycle", "MONTHLY"))).andExpect(status().isCreated()).andReturn());
    String id = inv.get("id").asText();
    var pay = Map.of("method", "BANK_TRANSFER", "amount", inv.get("amount").asText(), "reference", "NEFT123", "receivedAt", java.time.Instant.now().minusSeconds(60).toString(), "notes", "cheque cleared");
    String url = "/api/v1/platform/invoices/" + id + "/payments";
    mvc.perform(j(post(url), adm, pay)).andExpect(status().isPreconditionRequired()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
    mvc.perform(j(post(url), adm, Map.of("method", "BANK_TRANSFER", "amount", "1.00", "reference", "x", "receivedAt", java.time.Instant.now().toString())).header("Idempotency-Key", "pay-wrong-amount-1")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("AMOUNT_MISMATCH"));
    mvc.perform(j(post(url), adm, Map.of("method", "BITCOIN", "amount", inv.get("amount").asText(), "receivedAt", java.time.Instant.now().toString())).header("Idempotency-Key", "pay-bad-method-001")).andExpect(status().isUnprocessableEntity());
    mvc.perform(j(post(url), adm, Map.of("method", "CASH", "amount", inv.get("amount").asText(), "receivedAt", java.time.Instant.now().plusSeconds(86400).toString())).header("Idempotency-Key", "pay-future-date-01")).andExpect(status().isUnprocessableEntity());
    mvc.perform(j(post(url), adm, pay).header("Idempotency-Key", "pay-ok-idempotent-1")).andExpect(status().isCreated());
    mvc.perform(j(post(url), adm, pay).header("Idempotency-Key", "pay-ok-idempotent-1")).andExpect(status().isCreated()).andExpect(header().string("Idempotent-Replay", "true")); // double click: replayed, not repeated
    assertEquals(1, jdbc.queryForObject("select count(*) from subscription_payments where invoice_id=?::uuid", Integer.class, id));
    mvc.perform(j(post(url), adm, pay).header("Idempotency-Key", "pay-other-key-00001")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVOICE_NOT_DUE")); // a different key cannot pay it twice
    assertEquals("PAID", jdbc.queryForObject("select status from subscription_invoices where id=?::uuid", String.class, id));
    assertEquals("BANK_TRANSFER", jdbc.queryForObject("select method from subscription_payments where invoice_id=?::uuid", String.class, id));
    assertEquals("ACTIVE", jdbc.queryForObject("select status from subscriptions where tenant_id=?", String.class, o.tenant()));
    assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='PAYMENT_RECORDED'", Integer.class, o.tenant()));
    mvc.perform(get("/api/v1/outlets").header("Authorization", auth)).andExpect(status().isOk());                                      // the restaurant is back in business
  }
  @Test void recordingPaymentSettlesAPendingUpiClaim() throws Exception {
    String adm = admin(); var o = onboard(adm);
    jdbc.update("update subscriptions set trial_ends_at = now() - interval '10 days' where tenant_id=?", o.tenant());
    var inv = body(mvc.perform(j(post("/api/v1/platform/tenants/" + o.tenant() + "/invoices"), adm, Map.of("cycle", "MONTHLY"))).andExpect(status().isCreated()).andReturn());
    String id = inv.get("id").asText();
    String user = jdbc.queryForObject("select id::text from users where email=?", String.class, o.email());
    jdbc.update("insert into payment_claims(tenant_id,invoice_id,utr,claimed_by,status) values (?,?::uuid,?,?::uuid,'PENDING')", o.tenant(), id, String.format("UTR%012d", System.nanoTime() % 1000000000000L), user);
    mvc.perform(j(post("/api/v1/platform/invoices/" + id + "/void"), adm, Map.of("reason", "wrongly issued"))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CLAIM_PENDING"));
    mvc.perform(j(post("/api/v1/platform/invoices/" + id + "/payments"), adm, Map.of("method", "UPI", "amount", inv.get("amount").asText(), "receivedAt", java.time.Instant.now().toString())).header("Idempotency-Key", "pay-claim-settle-1")).andExpect(status().isCreated());
    assertEquals("CONFIRMED", jdbc.queryForObject("select status from payment_claims where invoice_id=?::uuid", String.class, id));
  }
  @Test void invoicesCanBeListedFilteredAndVoided() throws Exception {
    String adm = admin(); var o = onboard(adm);
    jdbc.update("update subscriptions set trial_ends_at = now() - interval '10 days' where tenant_id=?", o.tenant());
    var inv = body(mvc.perform(j(post("/api/v1/platform/tenants/" + o.tenant() + "/invoices"), adm, Map.of("cycle", "YEARLY"))).andExpect(status().isCreated()).andReturn());
    String id = inv.get("id").asText();
    mvc.perform(get("/api/v1/platform/invoices").param("tenantId", o.tenant().toString()).header("Authorization", adm)).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].status").value("DUE")).andExpect(jsonPath("$[0].restaurant").value("Onboarded Cafe")).andExpect(jsonPath("$[0].cycle").value("YEARLY"));
    mvc.perform(get("/api/v1/platform/invoices").param("status", "PAID").param("tenantId", o.tenant().toString()).header("Authorization", adm)).andExpect(jsonPath("$.length()").value(0));
    mvc.perform(j(post("/api/v1/platform/invoices/" + id + "/void"), adm, Map.of("reason", "ab"))).andExpect(status().isUnprocessableEntity());
    mvc.perform(j(post("/api/v1/platform/invoices/" + id + "/void"), adm, Map.of("reason", "issued by mistake"))).andExpect(status().isOk());
    assertEquals("VOID", jdbc.queryForObject("select status from subscription_invoices where id=?::uuid", String.class, id));
    mvc.perform(j(post("/api/v1/platform/invoices/" + id + "/void"), adm, Map.of("reason", "again please"))).andExpect(status().isConflict());
    mvc.perform(j(post("/api/v1/platform/invoices/" + UUID.randomUUID() + "/void"), adm, Map.of("reason", "no such invoice"))).andExpect(status().isNotFound());
  }
  @Test void restaurantListSearchesByNameAndEmailAndFiltersByStatus() throws Exception {
    String adm = admin(); var o = onboard(adm);
    mvc.perform(get("/api/v1/platform/tenants").param("q", o.email().substring(0, 8)).header("Authorization", adm)).andExpect(jsonPath("$[?(@.tenantId=='" + o.tenant() + "')]", hasSize(1)));
    mvc.perform(get("/api/v1/platform/tenants").param("q", "zzz-no-such-restaurant").header("Authorization", adm)).andExpect(jsonPath("$.length()").value(0));
    mvc.perform(get("/api/v1/platform/tenants").param("status", "TRIALING").param("q", o.email().substring(0, 8)).header("Authorization", adm)).andExpect(jsonPath("$.length()").value(1));
    mvc.perform(get("/api/v1/platform/tenants").param("status", "SUSPENDED").param("q", o.email().substring(0, 8)).header("Authorization", adm)).andExpect(jsonPath("$.length()").value(0));
  }
  @Test void dashboardCarriesTheNewOverviewNumbers() throws Exception {
    String adm = admin(); var o = onboard(adm);
    jdbc.update("update subscriptions set trial_ends_at = now() + interval '2 days' where tenant_id=?", o.tenant());
    mvc.perform(get("/api/v1/platform/dashboard").header("Authorization", adm)).andExpect(status().isOk())
        .andExpect(jsonPath("$.trialsEnding[?(@.tenantId=='" + o.tenant() + "')]", hasSize(1))).andExpect(jsonPath("$.overdueInvoices").isArray()).andExpect(jsonPath("$.estimatedMrr").isMap())
        .andExpect(jsonPath("$.openTickets").isNumber()).andExpect(jsonPath("$.averageRating30d").isNumber());
  }

  // ---------- plan features + guard annotations
  @Test void planFeaturesAreValidatedShownToTheRestaurantAndGated() throws Exception {
    String adm = admin();
    mvc.perform(j(post("/api/v1/platform/plans"), adm, Map.of("code", "BADF" + System.nanoTime() % 100000, "name", "Bad", "priceMonthly", "1", "priceYearly", "1", "trialDays", 1, "maxUsers", 1, "maxOutlets", 1, "features", Map.of("teleportation", true)))).andExpect(status().isUnprocessableEntity());
    mvc.perform(j(post("/api/v1/platform/plans"), adm, Map.of("code", "BADR" + System.nanoTime() % 100000, "name", "Bad", "priceMonthly", "1", "priceYearly", "1", "trialDays", 1, "maxUsers", 1, "maxOutlets", 1, "roleLimits", Map.of("WIZARD", 2)))).andExpect(status().isUnprocessableEntity());
    var o = onboard(adm);
    String auth = ready(o);
    mvc.perform(get("/api/v1/subscription").header("Authorization", auth)).andExpect(jsonPath("$.features.inventory").value(true)).andExpect(jsonPath("$.maxUsers").isNumber());
    var gate = jdbc.queryForObject("select features->>'delivery' from plans where id=(select plan_id from subscriptions where tenant_id=?)", String.class, o.tenant());
    assertEquals("true", gate);
  }
  @Autowired app.galla.subscription.FeatureGate gate;
  @Test void featureGateAllowsOnlyWhatThePlanIncludes() throws Exception {
    String adm = admin(); var o = onboard(adm);
    assertTrue(gate.has(o.tenant(), "inventory")); assertFalse(gate.has(o.tenant(), "no_such_feature"));
    String code = "NOINV" + System.nanoTime() % 100000;
    var np = body(mvc.perform(j(post("/api/v1/platform/plans"), adm, Map.of("code", code, "name", "Lite", "priceMonthly", "100", "priceYearly", "1000", "trialDays", 5, "maxUsers", 5, "maxOutlets", 1, "features", Map.of("inventory", false, "delivery", true)))).andExpect(status().isCreated()).andReturn());
    mvc.perform(j(post("/api/v1/platform/tenants/" + o.tenant() + "/subscription/change-plan"), adm, Map.of("planId", np.get("id").asText(), "immediate", true, "reason", "downgrade by request"))).andExpect(status().isOk());
    assertFalse(gate.has(o.tenant(), "inventory")); assertTrue(gate.has(o.tenant(), "delivery"));
    var ex = assertThrows(app.galla.common.ApiException.class, () -> gate.require(o.tenant(), "inventory"));
    assertEquals("FEATURE_NOT_IN_PLAN", ex.code());
    mvc.perform(j(patch("/api/v1/platform/plans/" + np.get("id").asText()), adm, Map.of("features", Map.of("inventory", true)))).andExpect(status().isOk());
    assertTrue(gate.has(o.tenant(), "inventory"));
  }
  @Test void inReadOnlyModeAnnotatedEndpointsAreRefusedButAllowedOnesStillWork() throws Exception {
    String adm = admin(); var o = onboard(adm);
    String auth = ready(o);
    String outlet = jdbc.queryForObject("select id::text from outlets where tenant_id=?", String.class, o.tenant());
    jdbc.update("update subscriptions set trial_ends_at = now() - interval '30 days' where tenant_id=?", o.tenant());
    jdbc.update("update platform_settings set value='READ_ONLY' where key='expired_access_mode'");
    try {
      mvc.perform(get("/api/v1/menu/categories").param("outletId", outlet).header("Authorization", auth)).andExpect(status().isOk());                                              // reading works
      mvc.perform(j(post("/api/v1/menu/categories"), auth, Map.of("outletId", outlet, "name", "New"))).andExpect(status().isPaymentRequired()).andExpect(jsonPath("$.code").value("SUBSCRIPTION_INACTIVE")); // writing does not
      mvc.perform(j(post("/api/v1/tickets"), auth, Map.of("subject", "Cannot add items", "category", "BILLING", "priority", "NORMAL", "description", "Please help"))).andExpect(status().isCreated());       // help always does
      mvc.perform(j(post("/api/v1/subscription/invoices"), auth, Map.of("cycle", "MONTHLY"))).andExpect(status().isOk());                                                            // so does paying
    } finally { jdbc.update("update platform_settings set value='LOCKED' where key='expired_access_mode'"); }
    // and in LOCKED mode everything except paying/help is refused
    mvc.perform(get("/api/v1/menu/categories").param("outletId", outlet).header("Authorization", auth)).andExpect(status().isPaymentRequired());
    mvc.perform(j(post("/api/v1/tickets"), auth, Map.of("subject", "Still locked out", "category", "BILLING", "priority", "HIGH", "description", "Help"))).andExpect(status().isCreated());
  }
}
