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
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Phase 1S: feedback prompt and support tickets, both sides (plan section 19). */
@SpringBootTest @AutoConfigureMockMvc
class HelpDeskTest extends IntegrationBase {
  @Autowired MockMvc mvc; @Autowired ObjectMapper om; @Autowired JdbcTemplate jdbc;
  static final AtomicInteger N = new AtomicInteger();
  record Acct(String auth, UUID tenant, String email) {}
  String json(Object o) throws Exception { return om.writeValueAsString(o); }
  JsonNode body(MvcResult r) throws Exception { return om.readTree(r.getResponse().getContentAsString()); }
  MockHttpServletRequestBuilder j(MockHttpServletRequestBuilder b, String auth, Object o) throws Exception { return b.header("Authorization", auth).contentType(MediaType.APPLICATION_JSON).content(json(o)); }
  Acct register() throws Exception {
    String email = "hd" + N.incrementAndGet() + System.nanoTime() % 100000 + "@x.io";
    var b = body(mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("restaurantName", "Help Dhaba", "ownerName", "O", "email", email, "password", "correct-horse-1")))).andExpect(status().isOk()).andReturn());
    return new Acct("Bearer " + b.get("accessToken").asText(), UUID.fromString(b.at("/user/tenantId").asText()), email);
  }
  String staff(String role) throws Exception {
    String adm = "Bearer " + body(mvc.perform(post("/api/v1/platform/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", "root@galla.test", "password", "super-admin-pass-1")))).andExpect(status().isOk()).andReturn()).get("accessToken").asText();
    if ("SUPER_ADMIN".equals(role)) return adm;
    String email = "sup" + System.nanoTime() + "@galla.test";
    mvc.perform(j(post("/api/v1/platform/users"), adm, Map.of("email", email, "name", "Sam Support", "role", "SUPPORT", "password", "support-pass-1234"))).andExpect(status().isCreated());
    return "Bearer " + body(mvc.perform(post("/api/v1/platform/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", email, "password", "support-pass-1234")))).andExpect(status().isOk()).andReturn()).get("accessToken").asText();
  }
  JsonNode raise(Acct a, String subject) throws Exception {
    return body(mvc.perform(j(post("/api/v1/tickets"), a.auth(), Map.of("subject", subject, "category", "BILLING", "priority", "HIGH", "description", "The total looks wrong on table 4",
        "context", Map.of("appVersion", "1.2.3", "route", "/billing", "password", "must-be-dropped", "browser", "x".repeat(500))))).andExpect(status().isCreated()).andReturn());
  }

  @Test void ticketLifecycleAcrossBothSidesKeepsInternalNotesPrivate() throws Exception {
    var a = register(); String sup = staff("SUPPORT");
    var t = raise(a, "Wrong total"); String id = t.get("id").asText();
    assertTrue(t.get("number").asText().matches("GL-TKT-\\d{6}"));
    assertEquals("OPEN", t.get("status").asText());
    assertEquals("1.2.3", t.at("/context/appVersion").asText()); assertTrue(t.get("context").path("password").isMissingNode());          // only whitelisted diagnostics are kept
    assertEquals(200, t.at("/context/browser").asText().length());                                                                         // and trimmed
    assertEquals("The total looks wrong on table 4", t.get("description").asText());
    // platform inbox
    mvc.perform(get("/api/v1/platform/tickets").param("tenantId", a.tenant().toString()).header("Authorization", sup)).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].restaurant").value("Help Dhaba"));
    mvc.perform(get("/api/v1/platform/tickets").param("status", "RESOLVED").param("tenantId", a.tenant().toString()).header("Authorization", sup)).andExpect(jsonPath("$.length()").value(0));
    // internal note then public reply
    mvc.perform(j(post("/api/v1/platform/tickets/" + id + "/reply"), sup, Map.of("body", "Check bill rounding rule #4", "internal", true))).andExpect(status().isOk());
    mvc.perform(get("/api/v1/tickets/" + id).header("Authorization", a.auth())).andExpect(jsonPath("$.messages.length()").value(1)).andExpect(jsonPath("$.ticket.status").value("OPEN")); // note invisible, status unchanged
    mvc.perform(j(post("/api/v1/platform/tickets/" + id + "/reply"), sup, Map.of("body", "Which bill number was it?"))).andExpect(status().isOk());
    mvc.perform(get("/api/v1/tickets/" + id).header("Authorization", a.auth())).andExpect(jsonPath("$.messages.length()").value(2)).andExpect(jsonPath("$.messages[1].authorType").value("PLATFORM_USER")).andExpect(jsonPath("$.messages[1].authorName").value("Sam Support")).andExpect(jsonPath("$.ticket.status").value("WAITING_CUSTOMER"));
    mvc.perform(get("/api/v1/platform/tickets/" + id).header("Authorization", sup)).andExpect(jsonPath("$.messages.length()").value(3));   // staff see everything
    // customer replies: reopens
    mvc.perform(j(post("/api/v1/tickets/" + id + "/messages"), a.auth(), Map.of("body", "Bill GL-12"))).andExpect(status().isCreated());
    mvc.perform(get("/api/v1/tickets/" + id).header("Authorization", a.auth())).andExpect(jsonPath("$.ticket.status").value("OPEN"));
    // resolve, assign, close
    mvc.perform(j(post("/api/v1/platform/tickets/" + id + "/status"), sup, Map.of("status", "RESOLVED"))).andExpect(status().isOk());
    mvc.perform(j(post("/api/v1/platform/tickets/" + id + "/status"), sup, Map.of("status", "NOPE"))).andExpect(status().isUnprocessableEntity());
    String supId = jdbc.queryForObject("select id::text from platform_users where role='SUPPORT' order by created_at desc limit 1", String.class);
    mvc.perform(j(post("/api/v1/platform/tickets/" + id + "/assign"), sup, Map.of("assigneeId", supId))).andExpect(status().isOk());
    mvc.perform(get("/api/v1/platform/tickets").param("assignee", supId).param("tenantId", a.tenant().toString()).header("Authorization", sup)).andExpect(jsonPath("$.length()").value(1));
    mvc.perform(post("/api/v1/tickets/" + id + "/close").header("Authorization", a.auth())).andExpect(status().isOk());
    mvc.perform(j(post("/api/v1/tickets/" + id + "/messages"), a.auth(), Map.of("body", "one more thing"))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TICKET_CLOSED"));
    assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='TICKET_CREATED'", Integer.class, a.tenant()));
    assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='TICKET_NOTE_ADDED'", Integer.class, a.tenant()));
  }
  @Test void ticketsAreIsolatedBetweenRestaurantsAndRolesSeeOnlyWhatTheyShould() throws Exception {
    var a = register(); var b = register();
    String id = raise(a, "Only mine").get("id").asText();
    mvc.perform(get("/api/v1/tickets/" + id).header("Authorization", b.auth())).andExpect(status().isNotFound());
    mvc.perform(j(post("/api/v1/tickets/" + id + "/messages"), b.auth(), Map.of("body", "intruder"))).andExpect(status().isNotFound());
    mvc.perform(post("/api/v1/tickets/" + id + "/close").header("Authorization", b.auth())).andExpect(status().isNotFound());
    mvc.perform(get("/api/v1/tickets").header("Authorization", b.auth())).andExpect(jsonPath("$.length()").value(0));
    // a cashier sees only their own tickets
    String cash = "cash" + System.nanoTime() + "@x.io";
    mvc.perform(j(post("/api/v1/users"), a.auth(), Map.of("name", "Cash", "email", cash, "role", "CASHIER", "password", "cashier-pass-12"))).andExpect(status().isCreated());
    String ca = "Bearer " + body(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", cash, "password", "cashier-pass-12")))).andExpect(status().isOk()).andReturn()).get("accessToken").asText();
    mvc.perform(get("/api/v1/tickets").header("Authorization", ca)).andExpect(jsonPath("$.length()").value(0));
    mvc.perform(get("/api/v1/tickets/" + id).header("Authorization", ca)).andExpect(status().isNotFound());
    mvc.perform(j(post("/api/v1/tickets"), ca, Map.of("subject", "Printer", "category", "PRINTING", "priority", "NORMAL", "description", "No bill prints"))).andExpect(status().isCreated());
    mvc.perform(get("/api/v1/tickets").header("Authorization", ca)).andExpect(jsonPath("$.length()").value(1));
    mvc.perform(get("/api/v1/tickets").header("Authorization", a.auth())).andExpect(jsonPath("$.length()").value(2));                    // the owner sees all
    mvc.perform(get("/api/v1/platform/tickets")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/v1/platform/tickets").header("Authorization", a.auth())).andExpect(status().isForbidden());                     // a restaurant token is not a platform token
  }
  @Test void validationAndRateLimit() throws Exception {
    var a = register();
    mvc.perform(j(post("/api/v1/tickets"), a.auth(), Map.of("subject", "x", "category", "BILLING", "priority", "NORMAL", "description", "d"))).andExpect(status().isUnprocessableEntity());
    mvc.perform(j(post("/api/v1/tickets"), a.auth(), Map.of("subject", "Fine subject", "category", "WRONG", "priority", "NORMAL", "description", "d"))).andExpect(status().isUnprocessableEntity());
    for (int i = 1; i <= 5; i++) raise(a, "Ticket number " + i);
    mvc.perform(j(post("/api/v1/tickets"), a.auth(), Map.of("subject", "Ticket number 6", "category", "BILLING", "priority", "NORMAL", "description", "d"))).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    var other = register(); raise(other, "A different restaurant is not limited");
  }
  @Test void feedbackPromptAppearsOnceNearTheEndOfTheTrialAndOnceAfter() throws Exception {
    var a = register();
    mvc.perform(get("/api/v1/feedback/prompt").header("Authorization", a.auth())).andExpect(jsonPath("$.show").value(false));            // 30 days left
    jdbc.update("update subscriptions set trial_ends_at = now() + interval '8 days' where tenant_id=?", a.tenant());
    mvc.perform(get("/api/v1/feedback/prompt").header("Authorization", a.auth())).andExpect(jsonPath("$.show").value(true)).andExpect(jsonPath("$.context").value("TRIAL_ENDING"));
    mvc.perform(j(post("/api/v1/feedback"), a.auth(), Map.of("rating", 4, "category", "TRIAL", "message", "Nice so far", "context", "TRIAL_ENDING"))).andExpect(status().isCreated());
    mvc.perform(get("/api/v1/feedback/prompt").header("Authorization", a.auth())).andExpect(jsonPath("$.show").value(false));            // never twice for the same moment
    jdbc.update("update subscriptions set trial_ends_at = now() - interval '1 hour' where tenant_id=?", a.tenant());
    mvc.perform(post("/api/v1/subscription/invoices").header("Authorization", a.auth()).contentType(MediaType.APPLICATION_JSON).content("{\"cycle\":\"MONTHLY\"}")).andExpect(status().isOk());
    mvc.perform(get("/api/v1/feedback/prompt").header("Authorization", a.auth())).andExpect(status().isOk()).andExpect(jsonPath("$.context").value("TRIAL_ENDED")); // still reachable while locked
    mvc.perform(j(post("/api/v1/feedback"), a.auth(), Map.of("rating", 2, "category", "BILLING", "message", "Locked too soon", "context", "TRIAL_ENDED"))).andExpect(status().isCreated());
    mvc.perform(get("/api/v1/feedback/prompt").header("Authorization", a.auth())).andExpect(jsonPath("$.show").value(false));
    mvc.perform(j(post("/api/v1/feedback"), a.auth(), Map.of("rating", 9, "category", "TRIAL"))).andExpect(status().isUnprocessableEntity());
    mvc.perform(j(post("/api/v1/feedback"), a.auth(), Map.of("rating", 3, "category", "NOPE"))).andExpect(status().isUnprocessableEntity());
  }
  @Test void platformSeesFeedbackSummary() throws Exception {
    var a = register(); String sup = staff("SUPPORT");
    mvc.perform(j(post("/api/v1/feedback"), a.auth(), Map.of("rating", 5, "category", "MENU", "message", "Love the menu screen"))).andExpect(status().isCreated());
    mvc.perform(j(post("/api/v1/feedback"), a.auth(), Map.of("rating", 3, "category", "MENU"))).andExpect(status().isCreated());
    mvc.perform(get("/api/v1/platform/feedback").param("tenantId", a.tenant().toString()).header("Authorization", sup)).andExpect(status().isOk())
        .andExpect(jsonPath("$.recent.length()").value(2)).andExpect(jsonPath("$.recent[?(@.message=='Love the menu screen')].restaurant", hasItem("Help Dhaba"))).andExpect(jsonPath("$.average30d").isNumber()).andExpect(jsonPath("$.byCategory.MENU").isNumber());
  }
}
