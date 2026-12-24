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


/** The home page's reviews: a restaurant allows it, platform staff approve it, and only then is it public. */
@SpringBootTest @AutoConfigureMockMvc
class PublicReviewsApiTest extends IntegrationBase {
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
  UUID leave(Acct a, int rating, String message, boolean allow) throws Exception {
    mvc.perform(j(post("/api/v1/feedback"), a.auth(), Map.of("rating", rating, "category", "GENERAL", "message", message, "allowPublic", allow))).andExpect(status().isCreated());
    return jdbc.queryForObject("SELECT id FROM feedback WHERE tenant_id=? ORDER BY created_at DESC LIMIT 1", UUID.class, a.tenant());
  }

  @Test void onlyApprovedAndAllowedGoodReviewsReachTheHomePage() throws Exception {
    var a = register(); String sup = staff("SUPPORT");
    mvc.perform(get("/api/v1/feedback/status").header("Authorization", a.auth())).andExpect(status().isOk()).andExpect(jsonPath("$.given").value(false)).andExpect(jsonPath("$.ask").value(false));   // a brand-new restaurant is not asked yet
    jdbc.update("UPDATE tenants SET created_at = now() - interval '5 days' WHERE id = ?", a.tenant());
    mvc.perform(get("/api/v1/feedback/status").header("Authorization", a.auth())).andExpect(jsonPath("$.ask").value(true));
    UUID id = leave(a, 5, "Billing is calm now", true);
    mvc.perform(get("/api/v1/feedback/status").header("Authorization", a.auth())).andExpect(jsonPath("$.given").value(true)).andExpect(jsonPath("$.ask").value(false));
    // allowed but not approved yet: not public
    mvc.perform(get("/api/v1/public/reviews")).andExpect(status().isOk()).andExpect(jsonPath("$[?(@.message=='Billing is calm now')]").isEmpty());
    mvc.perform(j(post("/api/v1/platform/feedback/" + id + "/approval"), sup, Map.of("approved", true))).andExpect(status().isOk());
    mvc.perform(get("/api/v1/public/reviews")).andExpect(jsonPath("$[?(@.message=='Billing is calm now')].restaurant").value(hasItem("Help Dhaba")));
    mvc.perform(j(post("/api/v1/platform/feedback/" + id + "/approval"), sup, Map.of("approved", false))).andExpect(status().isOk());
    mvc.perform(get("/api/v1/public/reviews")).andExpect(jsonPath("$[?(@.message=='Billing is calm now')]").isEmpty());
  }

  @Test void aReviewTheRestaurantDidNotAllowCannotBeApprovedAndLowRatingsStayPrivate() throws Exception {
    var a = register(); String sup = staff("SUPPORT");
    UUID private1 = leave(a, 5, "Private words", false);
    mvc.perform(j(post("/api/v1/platform/feedback/" + private1 + "/approval"), sup, Map.of("approved", true))).andExpect(status().isNotFound());
    UUID low = leave(a, 2, "Needs work on printing", true);
    mvc.perform(j(post("/api/v1/platform/feedback/" + low + "/approval"), sup, Map.of("approved", true))).andExpect(status().isOk());
    mvc.perform(get("/api/v1/public/reviews")).andExpect(jsonPath("$[?(@.message=='Needs work on printing')]").isEmpty());
    mvc.perform(get("/api/v1/public/reviews")).andExpect(jsonPath("$[?(@.message=='Private words')]").isEmpty());
  }
}
