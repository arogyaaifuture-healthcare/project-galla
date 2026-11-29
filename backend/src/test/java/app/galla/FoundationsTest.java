package app.galla;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.Future;
import java.util.List;
import java.util.ArrayList;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import java.util.concurrent.TimeUnit;

/** Phase 0 acceptance: RFC 7807 errors, trace ids, health, 401/403/404 on protected endpoints, and the Idempotency-Key contract. */
@SpringBootTest @AutoConfigureMockMvc @Import(FoundationsTest.Probe.class)
class FoundationsTest extends IntegrationBase {
  @Autowired MockMvc mvc; @Autowired ObjectMapper om; @Autowired JdbcTemplate jdbc;
  static final AtomicInteger RUNS = new AtomicInteger(); static final AtomicInteger FAILS = new AtomicInteger();

  @TestConfiguration static class Probe {
    @RestController static class KotProbe {
      @PostMapping("/api/v1/orders/{id}/kots") Map<String, Object> kot(@PathVariable String id, @RequestBody Map<String, Object> body) throws InterruptedException {
        Thread.sleep(50);
        if ("boom".equals(body.get("mode"))) { FAILS.incrementAndGet(); throw new IllegalStateException("boom"); }
        return Map.of("kot", RUNS.incrementAndGet());
      }
    }
  }

  String owner() throws Exception {
    String email = "fnd" + System.nanoTime() + "@x.io";
    var r = mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsString(Map.of("restaurantName", "R", "ownerName", "O", "email", email, "password", "correct-horse-1")))).andExpect(status().isOk()).andReturn();
    var j = om.readTree(r.getResponse().getContentAsString());
    OUTLET.set(jdbc.queryForObject("select id::text from outlets where tenant_id=?::uuid", String.class, j.at("/user/tenantId").asText()));
    return "Bearer " + j.get("accessToken").asText();
  }
  static final ThreadLocal<String> OUTLET = new ThreadLocal<>();
  MvcResult kot(String auth, String key, String body, int expected) throws Exception {
    var rq = post("/api/v1/orders/o1/kots").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON).content(body);
    if (key != null) rq.header("Idempotency-Key", key);
    return mvc.perform(rq).andExpect(status().is(expected)).andReturn();
  }

  // ---------- health + error model
  @Test void healthIsPublic() throws Exception { mvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP")); }
  @Test void unauthenticatedIs401Problem() throws Exception {
    mvc.perform(get("/api/v1/menu/categories")).andExpect(status().isUnauthorized())
        .andExpect(content().contentTypeCompatibleWith("application/problem+json")).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
        .andExpect(jsonPath("$.status").value(401)).andExpect(jsonPath("$.title").value("Unauthenticated")).andExpect(jsonPath("$.type").value("https://galla.app/problems/unauthenticated"))
        .andExpect(jsonPath("$.detail").isNotEmpty());
  }
  @Test void wrongRoleIs403Problem() throws Exception {
    mvc.perform(get("/api/v1/platform/dashboard").header("Authorization", owner())).andExpect(status().isForbidden())
        .andExpect(content().contentTypeCompatibleWith("application/problem+json")).andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }
  @Test void unknownRouteIs404NotFiveHundred() throws Exception {
    mvc.perform(get("/api/v1/does-not-exist").header("Authorization", owner())).andExpect(status().isNotFound())
        .andExpect(content().contentTypeCompatibleWith("application/problem+json")).andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }
  @Test void otherTenantsResourceIs404() throws Exception {
    String a = owner(); String outletA = OUTLET.get(); String b = owner();
    var cat = mvc.perform(post("/api/v1/menu/categories").header("Authorization", a).contentType(MediaType.APPLICATION_JSON).content("{\"outletId\":\"" + outletA + "\",\"name\":\"Mains\"}")).andExpect(status().is2xxSuccessful()).andReturn();
    String id = om.readTree(cat.getResponse().getContentAsString()).get("id").asText();
    mvc.perform(patch("/api/v1/menu/categories/" + id).header("Authorization", b).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Hacked\"}")).andExpect(status().isNotFound());
  }
  @Test void validationProblemCarriesFieldErrors() throws Exception {
    mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"nope\",\"password\":\"\"}")).andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED")).andExpect(jsonPath("$.fieldErrors[0].field").isNotEmpty()).andExpect(jsonPath("$.traceId").isNotEmpty());
  }
  @Test void traceIdIsEchoedAndSanitised() throws Exception {
    var r = mvc.perform(get("/api/v1/menu/categories").header("X-Request-Id", "trace-abc-12345")).andExpect(status().isUnauthorized()).andExpect(header().string("X-Request-Id", "trace-abc-12345")).andExpect(jsonPath("$.traceId").value("trace-abc-12345")).andReturn();
    Assertions.assertNotNull(r);
    var r2 = mvc.perform(get("/api/v1/menu/categories").header("X-Request-Id", "bad id with spaces!")).andReturn();
    Assertions.assertTrue(r2.getResponse().getHeader("X-Request-Id").matches("[0-9a-f-]{36}"));
  }

  // ---------- idempotency
  @Test void keyIsRequiredOnGuardedPost() throws Exception {
    kot(owner(), null, "{\"a\":1}", 428); // no key
    mvc.perform(post("/api/v1/orders/o1/kots").header("Authorization", owner()).header("Idempotency-Key", "x y").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_INVALID"));
  }
  @Test void sameKeySameBodyReplaysWithoutRunningAgain() throws Exception {
    String a = owner(); int before = RUNS.get();
    var first = kot(a, "key-replay-0001", "{\"a\":1}", 200);
    var second = kot(a, "key-replay-0001", "{\"a\":1}", 200);
    Assertions.assertEquals(om.readTree(first.getResponse().getContentAsString()), om.readTree(second.getResponse().getContentAsString())); // jsonb may re-space the text
    Assertions.assertEquals("true", second.getResponse().getHeader("Idempotent-Replay"));
    Assertions.assertEquals(before + 1, RUNS.get());
  }
  @Test void sameKeyDifferentBodyIs422() throws Exception {
    String a = owner();
    kot(a, "key-reuse-00001", "{\"a\":1}", 200);
    mvc.perform(post("/api/v1/orders/o1/kots").header("Authorization", a).header("Idempotency-Key", "key-reuse-00001").contentType(MediaType.APPLICATION_JSON).content("{\"a\":2}"))
        .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
  }
  @Test void keysAreScopedPerUser() throws Exception {
    int before = RUNS.get();
    kot(owner(), "key-shared-0001", "{\"a\":1}", 200); kot(owner(), "key-shared-0001", "{\"a\":1}", 200);
    Assertions.assertEquals(before + 2, RUNS.get());
  }
  @Test void serverErrorsAreNotStoredSoRetryRuns() throws Exception {
    String a = owner(); int before = FAILS.get();
    kot(a, "key-boom-000001", "{\"mode\":\"boom\"}", 500);
    kot(a, "key-boom-000001", "{\"mode\":\"boom\"}", 500);
    Assertions.assertEquals(before + 2, FAILS.get());
    Assertions.assertEquals(0, jdbc.queryForObject("select count(*) from idempotency_keys where key='key-boom-000001'", Integer.class));
  }
  @Test void parallelDoubleSubmitRunsOnce() throws Exception {
    String a = owner(); int before = RUNS.get();
    ExecutorService ex = Executors.newFixedThreadPool(6);
    List<Future<Integer>> fs = new ArrayList<>();
    for (int i = 0; i < 6; i++) fs.add(ex.submit(() -> mvc.perform(post("/api/v1/orders/o1/kots").header("Authorization", a).header("Idempotency-Key", "key-parallel-001").contentType(MediaType.APPLICATION_JSON).content("{\"a\":1}")).andReturn().getResponse().getStatus()));
    int ok = 0;
    for (var f : fs) { int st = f.get(); Assertions.assertTrue(st == 200 || st == 409, "status " + st); if (st == 200) ok++; }
    ex.shutdown();
    Assertions.assertEquals(before + 1, RUNS.get(), "the handler must run exactly once");
    Assertions.assertTrue(ok >= 1);
  }
}
