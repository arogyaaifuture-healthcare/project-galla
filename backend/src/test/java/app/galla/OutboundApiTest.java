package app.galla;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import app.galla.integration.FakePlatformAdapter;
import app.galla.integration.InboundOrder;
import app.galla.integration.OrderInboxService;
import app.galla.integration.OutboundService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/** What Galla sends back to a platform: queued by the action, delivered by the worker, retried, never duplicated (Phase 6 slice 4). */
@TestPropertySource(properties = {"galla.integration.key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=", "galla.integration.fake-platform=true"})
class OutboundApiTest extends TenantApiBase {
  @Autowired OrderInboxService inbox; @Autowired OutboundService outbound; @Autowired FakePlatformAdapter fake;
  private static final String URL = "/api/v1/integrations/orders/";
  @BeforeEach void clean() { fake.clear(); jdbc.update("update integration_sync_jobs set status='FAILED' where status in ('PENDING','SENDING')"); }

  private UUID account(Acct a, String provider, String credentials) throws Exception {
    var in = new HashMap<String, Object>(Map.of("outletId", a.outlet(), "provider", provider, "displayName", "Test platform", "externalStoreId", "store-" + UUID.randomUUID(), "credentials", credentials));
    return id(post(a, "/api/v1/integrations/accounts", in).andExpect(status().isCreated()));
  }
  private UUID naan(Acct a) throws Exception {
    var station = id(post(a, "/api/v1/stations", Map.of("outletId", a.outlet(), "name", "Tandoor")).andExpect(status().isCreated()));
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Breads")).andExpect(status().isCreated()));
    var item = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Butter Naan", "basePrice", "40.00")).andExpect(status().isCreated()));
    jdbc.update("update menu_items set station_id=? where id=?", station, item);
    return item;
  }
  private UUID mappedOrder(Acct a, UUID acc, String ext) throws Exception {
    var item = naan(a);
    jdbc.update("insert into external_item_mappings (tenant_id, integration_account_id, external_item_id, external_variant_id, status, menu_item_id) values (?,?,?,?,?,?)", a.tenant(), acc, "p1", "", "MAPPED", item);
    return inbox.receive(acc, new InboundOrder(ext, Instant.now(), List.of(new InboundOrder.Line("p1", null, "Naan", BigDecimal.ONE, BigDecimal.TEN)), "PREPAID", BigDecimal.TEN, null, "{}")).id();
  }
  private int jobs(UUID acc, String type) { return jdbc.queryForObject("select count(*) from integration_sync_jobs where integration_account_id=? and job_type=?", Integer.class, acc, type); }
  private Map<String, Object> job(UUID acc, String type) { return jdbc.queryForMap("select status, attempts, last_error, payload::text as payload, next_attempt_at, sent_at from integration_sync_jobs where integration_account_id=? and job_type=?", acc, type); }
  private int events(UUID ext, String direction, String status) { return jdbc.queryForObject("select count(*) from external_status_events where external_order_id=? and direction=? and status=?", Integer.class, ext, direction, status); }

  @Test void acceptingQueuesOneJobAndTheWorkerDeliversItOnce() throws Exception {
    var a = register(); var acc = account(a, "provx", "good-creds"); var id = mappedOrder(a, acc, "P-100");
    post(a, URL + id + "/accept", Map.of()).andExpect(status().isOk());
    post(a, URL + id + "/accept", Map.of()).andExpect(status().isOk());
    assertEquals(1, jobs(acc, "ACCEPT"), "accepting twice queues one job");
    assertEquals("PENDING", job(acc, "ACCEPT").get("status"));
    assertEquals(0, fake.calls().size(), "nothing is sent while the customer-facing request runs");
    assertTrue(outbound.runDue() >= 1);
    var call = fake.calls().get(0);
    assertEquals("ACCEPT", call.jobType()); assertEquals("P-100", call.externalOrderId());
    assertEquals("SENT", job(acc, "ACCEPT").get("status")); assertNotNull(job(acc, "ACCEPT").get("sent_at"));
    assertEquals(1, events(id, "OUTBOUND", "ACCEPTED"));
    assertNotNull(jdbc.queryForObject("select last_sync_at from integration_accounts where id=?", java.sql.Timestamp.class, acc));
    outbound.runDue();
    assertEquals(1, fake.calls().size(), "a delivered job is never sent again");
  }

  @Test void rejectingAndAPlatformCancelQueueTheirJobs() throws Exception {
    var a = register(); var acc = account(a, "provx", "good-creds"); var id = mappedOrder(a, acc, "P-1");
    post(a, URL + id + "/reject", Map.of("reason", "Kitchen is full")).andExpect(status().isOk());
    assertEquals(1, jobs(acc, "REJECT")); assertTrue(job(acc, "REJECT").get("payload").toString().contains("Kitchen is full"));
    var other = inbox.receive(acc, new InboundOrder("P-2", Instant.now(), List.of(new InboundOrder.Line("p1", null, "Naan", BigDecimal.ONE, BigDecimal.TEN)), "COD", null, null, "{}")).id();
    inbox.applyProviderStatus(acc, "P-2", app.galla.integration.ExternalStatus.CANCELLED, "ev-1", "Changed mind");
    assertEquals(1, jobs(acc, "ACK_CANCEL"));
    outbound.runDue();
    assertEquals(List.of("ACK_CANCEL", "REJECT"), fake.calls().stream().map(c -> c.jobType()).sorted().toList());
    assertEquals(1, events(id, "OUTBOUND", "REJECTED")); assertEquals(1, events(other, "OUTBOUND", "CANCELLED"));
  }

  @Test void aTemporaryFailureIsRetriedLaterAndGivenUpAfterEightTries() throws Exception {
    var a = register(); var acc = account(a, "provx", "fail-temporary"); var id = mappedOrder(a, acc, "P-1");
    post(a, URL + id + "/accept", Map.of()).andExpect(status().isOk());
    outbound.runDue();
    var j = job(acc, "ACCEPT");
    assertEquals("PENDING", j.get("status")); assertEquals(1, j.get("attempts")); assertEquals("provx is not answering", j.get("last_error"));
    assertTrue(((java.sql.Timestamp) j.get("next_attempt_at")).toInstant().isAfter(Instant.now().plusSeconds(10)), "waits before the next try");
    assertEquals("provx is not answering", jdbc.queryForObject("select last_error from integration_accounts where id=?", String.class, acc));
    outbound.runDue();
    assertEquals(1, job(acc, "ACCEPT").get("attempts"), "not due yet, so not tried again");
    for (int i = 2; i <= 8; i++) { jdbc.update("update integration_sync_jobs set next_attempt_at = now() where integration_account_id=?", acc); outbound.runDue(); }
    assertEquals("FAILED", job(acc, "ACCEPT").get("status")); assertEquals(8, job(acc, "ACCEPT").get("attempts"));
    assertEquals(0, events(id, "OUTBOUND", "ACCEPTED"));
  }

  @Test void aRefusalIsNotRetried() throws Exception {
    var a = register(); var acc = account(a, "provx", "fail-permanent"); var id = mappedOrder(a, acc, "P-1");
    post(a, URL + id + "/accept", Map.of()).andExpect(status().isOk());
    outbound.runDue();
    assertEquals("FAILED", job(acc, "ACCEPT").get("status")); assertEquals(1, job(acc, "ACCEPT").get("attempts"));
  }

  @Test void aPlatformWithoutAnAdapterQueuesNothing() throws Exception {
    var a = register(); var acc = account(a, "zomato", "creds"); var id = mappedOrder(a, acc, "Z-1");
    post(a, URL + id + "/accept", Map.of()).andExpect(status().isOk());
    assertEquals(0, jobs(acc, "ACCEPT"));
  }

  @Test void aJobIsNotLostWhenAnotherServerCrashedMidSend() throws Exception {
    var a = register(); var acc = account(a, "provx", "good-creds"); var id = mappedOrder(a, acc, "P-1");
    post(a, URL + id + "/accept", Map.of()).andExpect(status().isOk());
    jdbc.update("update integration_sync_jobs set status='SENDING', attempts=1, next_attempt_at = now() - interval '1 minute' where integration_account_id=?", acc);
    outbound.runDue();
    assertEquals("SENT", job(acc, "ACCEPT").get("status")); assertEquals(2, job(acc, "ACCEPT").get("attempts"));
  }
}
