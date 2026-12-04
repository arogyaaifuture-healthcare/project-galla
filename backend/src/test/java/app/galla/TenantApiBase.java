package app.galla;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/** Shared helpers for tenant-facing API tests: register a restaurant, call endpoints as its owner, read JSON. */
@SpringBootTest @AutoConfigureMockMvc
abstract class TenantApiBase extends IntegrationBase {
  @Autowired protected MockMvc mvc; @Autowired protected ObjectMapper om; @Autowired protected JdbcTemplate jdbc;
  protected static final String PW = "correct-horse-1";
  private static final AtomicInteger SEQ = new AtomicInteger();

  protected record Acct(String token, UUID tenant, UUID outlet, UUID user) {}

  protected String json(Object o) throws Exception { return om.writeValueAsString(o); }
  protected JsonNode body(MvcResult r) throws Exception { return om.readTree(r.getResponse().getContentAsString()); }
  protected Acct register() throws Exception {
    var email = "owner" + SEQ.incrementAndGet() + "-" + UUID.randomUUID().toString().substring(0, 6) + "@t.io";
    var r = mvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
        .content(json(Map.of("restaurantName", "Spice " + email, "ownerName", "Asha", "email", email, "password", PW)))).andExpect(status().isOk()).andReturn();
    var b = body(r); var tenant = UUID.fromString(b.at("/user/tenantId").asText());
    var outlet = jdbc.queryForObject("select id from outlets where tenant_id=?", UUID.class, tenant);
    return new Acct(b.get("accessToken").asText(), tenant, outlet, UUID.fromString(b.at("/user/id").asText()));
  }
  /** Adds a staff member with this role to the owner's restaurant and signs them in. */
  protected Acct staff(Acct owner, String role) throws Exception {
    var email = role.toLowerCase() + SEQ.incrementAndGet() + "-" + UUID.randomUUID().toString().substring(0, 6) + "@t.io";
    post(owner, "/api/v1/users", Map.of("name", "Staff " + role, "email", email, "role", role, "password", PW)).andExpect(status().isCreated());
    var r = mvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
        .content(json(Map.of("email", email, "password", PW, "role", role)))).andExpect(status().isOk()).andReturn();
    var b = body(r);
    return new Acct(b.get("accessToken").asText(), owner.tenant(), owner.outlet(), UUID.fromString(b.at("/user/id").asText()));
  }
  protected ResultActions post(Acct a, String url, Object body) throws Exception {
    var rq = MockMvcRequestBuilders.post(url).header("Authorization", "Bearer " + a.token()).contentType(MediaType.APPLICATION_JSON).content(json(body));
    if (url.matches("^/api/v1/orders/[^/]+/(kots|bills)$") || url.matches("^/api/v1/bills/[^/]+/payments$") || url.equals("/api/v1/day-closing/close")) rq.header("Idempotency-Key", "t-" + UUID.randomUUID());   // money-affecting POSTs require one (plan section 3)
    return mvc.perform(rq);
  }
  protected ResultActions patch(Acct a, String url, Object body) throws Exception {
    return mvc.perform(MockMvcRequestBuilders.patch(url).header("Authorization", "Bearer " + a.token()).contentType(MediaType.APPLICATION_JSON).content(json(body)));
  }
  protected ResultActions put(Acct a, String url, Object body) throws Exception {
    return mvc.perform(MockMvcRequestBuilders.put(url).header("Authorization", "Bearer " + a.token()).contentType(MediaType.APPLICATION_JSON).content(json(body)));
  }
  protected ResultActions delete(Acct a, String url) throws Exception { return mvc.perform(MockMvcRequestBuilders.delete(url).header("Authorization", "Bearer " + a.token())); }
  protected ResultActions get(Acct a, String url) throws Exception { return mvc.perform(MockMvcRequestBuilders.get(url).header("Authorization", "Bearer " + a.token())); }
  /** The id of a created thing: top-level "id", or "order.id" for an order detail. */
  protected UUID id(ResultActions r) throws Exception { var b = body(r.andReturn()); var n = b.has("id") ? b.get("id") : b.at("/order/id"); return UUID.fromString(n.asText()); }
}
