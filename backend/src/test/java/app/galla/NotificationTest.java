package app.galla;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import app.galla.notify.EmailSender;
import app.galla.notify.NotificationService;
import app.galla.notify.OutboxRepository;
import app.galla.notify.TrialReminderService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest @AutoConfigureMockMvc @Import(NotificationTest.Fake.class)
class NotificationTest extends IntegrationBase {
  record Mail(String to, String subject, String body) {}
  static class Recorder implements EmailSender {
    final List<Mail> sent = new CopyOnWriteArrayList<>(); volatile boolean fail;
    @Override public void send(String to, String subject, String body) { if (fail) throw new IllegalStateException("smtp down"); sent.add(new Mail(to, subject, body)); }
  }
  @TestConfiguration static class Fake { @Bean @Primary Recorder recorder() { return new Recorder(); } }

  @Autowired MockMvc mvc; @Autowired ObjectMapper om; @Autowired JdbcTemplate jdbc; @Autowired Recorder rec;
  @Autowired TrialReminderService reminders; @Autowired NotificationService notifications; @Autowired OutboxRepository outbox;
  static final AtomicInteger N = new AtomicInteger();
  record Acct(String auth, UUID tenant, String email) {}
  String json(Object o) throws Exception { return om.writeValueAsString(o); }
  JsonNode body(MvcResult r) throws Exception { return om.readTree(r.getResponse().getContentAsString()); }

  @BeforeEach void clean() {
    jdbc.update("delete from notification_outbox"); rec.sent.clear(); rec.fail = false;
    jdbc.update("update plans set price_monthly=500, price_yearly=5000 where code='STANDARD'");
    jdbc.update("insert into platform_settings(key,value) values ('upi_vpa','galla@okbank'),('upi_payee_name','Galla Tech') on conflict (key) do update set value=excluded.value");
  }
  Acct register() throws Exception {
    String email = "nt" + N.incrementAndGet() + "@x.io";
    var r = mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("restaurantName", "Spice Hub", "ownerName", "O", "email", email, "password", "correct-horse-1")))).andExpect(status().isOk()).andReturn();
    var b = body(r); return new Acct("Bearer " + b.get("accessToken").asText(), UUID.fromString(b.at("/user/tenantId").asText()), email);
  }
  int count(Acct a, String template) { return jdbc.queryForObject("select count(*) from notification_outbox where tenant_id=? and template_code=?", Integer.class, a.tenant(), template); }
  void trialEnds(Acct a, String interval) { jdbc.update("update subscriptions set trial_ends_at = now() + cast(? as interval) where tenant_id=?", interval, a.tenant()); }

  @Test void trialEndingNoticeIsQueuedOnceSentOnceAndRepeatedAfterAnExtension() throws Exception {
    var a = register(); trialEnds(a, "23 hours 55 minutes");
    reminders.run(); assertEquals(1, count(a, "TRIAL_ENDING"));
    reminders.run(); reminders.run(); assertEquals(1, count(a, "TRIAL_ENDING"));              // the hourly job never repeats a notice
    notifications.dispatchDue();
    var mine = rec.sent.stream().filter(m -> m.to().equals(a.email())).toList();
    assertEquals(1, mine.size()); assertEquals("Your Galla free trial ends in 1 day", mine.get(0).subject()); assertTrue(mine.get(0).body().contains("Spice Hub"));
    assertEquals("SENT", jdbc.queryForObject("select status from notification_outbox where tenant_id=?", String.class, a.tenant()));
    notifications.dispatchDue(); assertEquals(1, rec.sent.stream().filter(m -> m.to().equals(a.email())).count());  // already sent: not sent again
    trialEnds(a, "2 days 23 hours");                                                              // trial extended: a new end date earns a new notice
    reminders.run(); assertEquals(2, count(a, "TRIAL_ENDING"));
  }
  @Test void trialRemindersGoOutAtSevenThreeAndOneDaysEachOnce() throws Exception {
    var a = register();
    trialEnds(a, "10 days"); reminders.run(); assertEquals(0, count(a, "TRIAL_ENDING"));          // too early
    trialEnds(a, "6 days 20 hours"); reminders.run(); reminders.run(); assertEquals(1, count(a, "TRIAL_ENDING"));
    trialEnds(a, "2 days 20 hours"); reminders.run(); assertEquals(2, count(a, "TRIAL_ENDING"));  // T-3
    trialEnds(a, "20 hours"); reminders.run(); reminders.run(); assertEquals(3, count(a, "TRIAL_ENDING")); // T-1
    notifications.dispatchDue();
    var subjects = rec.sent.stream().filter(m -> m.to().equals(a.email())).map(Mail::subject).toList();
    assertEquals(3, subjects.size()); assertTrue(subjects.stream().anyMatch(x -> x.contains("7 days")), subjects.toString()); assertTrue(subjects.stream().anyMatch(x -> x.contains("1 day")), subjects.toString());
    trialEnds(a, "-1 hour"); reminders.run(); assertEquals(1, count(a, "TRIAL_ENDED"));            // T-0: the end-of-trial notice
  }
  @Test void noNoticeWhileTheTrialIsLongAndOneWhenItHasEnded() throws Exception {
    var a = register(); reminders.run(); assertEquals(0, count(a, "TRIAL_ENDING") + count(a, "TRIAL_ENDED"));
    trialEnds(a, "-2 days"); reminders.run(); assertEquals(1, count(a, "TRIAL_ENDED"));
    trialEnds(a, "-10 days"); reminders.run(); reminders.run();                                    // still the same trial, now locked: one more notice at most for the new date
    assertTrue(count(a, "TRIAL_ENDED") <= 2);
  }
  @Test void renewalNoticeOnlyForPlansThatWillRenew() throws Exception {
    var a = register(); var b = register();
    for (var t : List.of(a, b)) jdbc.update("update subscriptions set status='ACTIVE', billing_anchor_at=now()-interval '28 days', current_period_start=now()-interval '28 days', current_period_end=now()+interval '2 days' where tenant_id=?", t.tenant());
    jdbc.update("update subscriptions set cancel_at_period_end=true where tenant_id=?", b.tenant());
    reminders.run(); assertEquals(1, count(a, "RENEWAL_DUE")); assertEquals(0, count(b, "RENEWAL_DUE"));
    jdbc.update("update subscriptions set current_period_end=now()-interval '20 days' where tenant_id=?", a.tenant());
    reminders.run(); assertEquals(1, count(a, "PLAN_ENDED"));
  }
  @Test void suspendedRestaurantsAreLeftAlone() throws Exception {
    var a = register(); trialEnds(a, "1 day"); jdbc.update("update tenants set status='SUSPENDED' where id=?", a.tenant());
    reminders.run(); assertEquals(0, count(a, "TRIAL_ENDING"));
  }
  @Test void failedSendsAreRetriedWithBackoffThenGiveUp() throws Exception {
    var a = register(); trialEnds(a, "1 day"); reminders.run(); rec.fail = true;
    assertEquals(0, notifications.dispatchDue());
    var row = jdbc.queryForMap("select status, attempts, last_error, next_attempt_at > now() as later from notification_outbox where tenant_id=?", a.tenant());
    assertEquals("PENDING", row.get("status")); assertEquals(1, row.get("attempts")); assertTrue(String.valueOf(row.get("last_error")).contains("smtp down")); assertEquals(true, row.get("later"));
    notifications.dispatchDue(); assertEquals(1, jdbc.queryForObject("select attempts from notification_outbox where tenant_id=?", Integer.class, a.tenant()));   // not due yet
    for (int i = 2; i <= 5; i++) { jdbc.update("update notification_outbox set next_attempt_at=now() where tenant_id=?", a.tenant()); notifications.dispatchDue(); }
    assertEquals("FAILED", jdbc.queryForObject("select status from notification_outbox where tenant_id=?", String.class, a.tenant()));
    rec.fail = false; jdbc.update("update notification_outbox set next_attempt_at=now() where tenant_id=?", a.tenant());
    assertEquals(0, notifications.dispatchDue()); assertTrue(rec.sent.isEmpty());
  }
  @Test void recoveryAfterOneFailureDeliversTheMail() throws Exception {
    var a = register(); trialEnds(a, "1 day"); reminders.run();
    rec.fail = true; notifications.dispatchDue(); rec.fail = false;
    jdbc.update("update notification_outbox set next_attempt_at=now() where tenant_id=?", a.tenant());
    assertEquals(1, notifications.dispatchDue()); assertEquals("SENT", jdbc.queryForObject("select status from notification_outbox where tenant_id=?", String.class, a.tenant()));
  }
  String adminToken() throws Exception { return "Bearer " + body(mvc.perform(post("/api/v1/platform/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", "root@galla.test", "password", "super-admin-pass-1")))).andExpect(status().isOk()).andReturn()).get("accessToken").asText(); }

  @Test void theSuperAdminIsToldAboutAPaymentToConfirmAndTheOwnerAboutASuspension() throws Exception {
    var a = register(); var admin = adminToken();
    jdbc.update("update subscriptions set trial_ends_at = now() - interval '10 days' where tenant_id=?", a.tenant());
    String inv = body(mvc.perform(post("/api/v1/subscription/invoices").header("Authorization", a.auth()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("cycle", "MONTHLY")))).andExpect(status().isOk()).andReturn()).get("id").asText();
    mvc.perform(post("/api/v1/subscription/invoices/" + inv + "/claim").header("Authorization", a.auth()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("utr", "ALERT" + N.incrementAndGet() + "REF77")))).andExpect(status().isCreated());
    assertEquals(1, jdbc.queryForObject("select count(*) from notification_outbox where tenant_id=? and template_code='PAYMENT_CLAIM_ADMIN_ALERT' and recipient='root@galla.test'", Integer.class, a.tenant()));
    mvc.perform(post("/api/v1/platform/tenants/" + a.tenant() + "/suspend").header("Authorization", admin).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("reason", "Unpaid dues")))).andExpect(status().isOk());
    mvc.perform(post("/api/v1/platform/tenants/" + a.tenant() + "/reactivate").header("Authorization", admin).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("reason", "Paid")))).andExpect(status().isOk());
    assertEquals(1, count(a, "RESTAURANT_SUSPENDED")); assertEquals(1, count(a, "RESTAURANT_REACTIVATED"));
    notifications.dispatchDue();
    assertTrue(rec.sent.stream().anyMatch(m -> m.to().equals(a.email()) && m.subject().equals("Your Galla account has been paused") && m.body().contains("Unpaid dues")));
  }

  @Test void theEmailLogShowsWhatWasSentAndAFailedMailCanBeSentAgain() throws Exception {
    var a = register(); var admin = adminToken();
    notifications.emailOwners(a.tenant(), "TRIAL_ENDED", Map.of("date", "1 Jan 2027"), "log-test:" + a.tenant());
    rec.fail = true; notifications.dispatchDue();
    jdbc.update("update notification_outbox set status='FAILED', last_error='smtp down' where tenant_id=? and template_code='TRIAL_ENDED'", a.tenant());
    var log = body(mvc.perform(get("/api/v1/platform/mail-log").header("Authorization", admin)).andExpect(status().isOk()).andReturn());
    assertTrue(log.at("/counts/FAILED").asInt() >= 1);
    String id = null; for (var row : log.get("rows")) if (row.get("template").asText().equals("TRIAL_ENDED") && row.get("recipient").asText().equals(a.email())) id = row.get("id").asText();
    assertNotNull(id);
    mvc.perform(get("/api/v1/platform/mail-log")).andExpect(status().is4xxClientError());
    rec.fail = false;
    mvc.perform(post("/api/v1/platform/mail-log/" + id + "/retry").header("Authorization", admin)).andExpect(status().isOk());
    mvc.perform(post("/api/v1/platform/mail-log/" + id + "/retry").header("Authorization", admin)).andExpect(status().isConflict());
    notifications.dispatchDue();
    assertEquals("SENT", jdbc.queryForObject("select status from notification_outbox where id=?::uuid", String.class, id));
  }

  @Test void paymentDecisionsEmailTheOwner() throws Exception {
    var a = register(); var admin = "Bearer " + body(mvc.perform(post("/api/v1/platform/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", "root@galla.test", "password", "super-admin-pass-1")))).andExpect(status().isOk()).andReturn()).get("accessToken").asText();
    jdbc.update("update subscriptions set trial_ends_at = now() - interval '10 days' where tenant_id=?", a.tenant());
    String inv = body(mvc.perform(post("/api/v1/subscription/invoices").header("Authorization", a.auth()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("cycle", "MONTHLY")))).andExpect(status().isOk()).andReturn()).get("id").asText();
    mvc.perform(post("/api/v1/subscription/invoices/" + inv + "/claim").header("Authorization", a.auth()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("utr", "WRONG" + N.incrementAndGet() + "REF99")))).andExpect(status().isCreated());
    String claim = jdbc.queryForObject("select id::text from payment_claims where invoice_id=?::uuid", String.class, inv);
    mvc.perform(post("/api/v1/platform/claims/" + claim + "/reject").header("Authorization", admin).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("reason", "No such payment")))).andExpect(status().isOk());
    assertEquals(1, count(a, "PAYMENT_REJECTED"));
    mvc.perform(post("/api/v1/subscription/invoices/" + inv + "/claim").header("Authorization", a.auth()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("utr", "RIGHT" + N.incrementAndGet() + "REF99")))).andExpect(status().isCreated());
    String claim2 = jdbc.queryForObject("select id::text from payment_claims where invoice_id=?::uuid and status='PENDING'", String.class, inv);
    mvc.perform(post("/api/v1/platform/claims/" + claim2 + "/confirm").header("Authorization", admin)).andExpect(status().isOk());
    assertEquals(1, count(a, "PAYMENT_CONFIRMED"));
    notifications.dispatchDue();
    var subjects = rec.sent.stream().filter(m -> m.to().equals(a.email())).map(Mail::subject).toList();
    assertTrue(subjects.contains("We could not confirm your payment") && subjects.contains("Payment received — thank you"), subjects.toString());
    assertTrue(rec.sent.stream().filter(m -> m.subject().startsWith("We could not")).findFirst().orElseThrow().body().contains("No such payment"));
  }
  @Test void aRolledBackConfirmationQueuesNoEmail() throws Exception {
    var a = register();
    mvc.perform(post("/api/v1/platform/claims/" + UUID.randomUUID() + "/confirm").header("Authorization", "Bearer " + body(mvc.perform(post("/api/v1/platform/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", "root@galla.test", "password", "super-admin-pass-1")))).andReturn()).get("accessToken").asText())).andExpect(status().isNotFound());
    assertEquals(0, count(a, "PAYMENT_CONFIRMED"));
  }
  @Test void twoServersDispatchingAtOnceNeverSendTheSameMailTwice() throws Exception {
    var a = register();
    for (int i = 0; i < 40; i++) outbox.enqueueEmail(a.tenant(), "bulk" + i + "@x.io", "RENEWAL_DUE", Map.of("restaurant", "R", "date", "d", "url", "u"), "bulk:" + a.tenant() + ":" + i);
    var pool = Executors.newFixedThreadPool(2); var total = new AtomicInteger();
    Runnable worker = () -> { int n; do { n = notifications.dispatchDue(); total.addAndGet(n); } while (n > 0); };
    pool.submit(worker); pool.submit(worker); pool.shutdown(); assertTrue(pool.awaitTermination(60, TimeUnit.SECONDS));
    assertEquals(40, total.get()); assertEquals(40, rec.sent.size()); assertEquals(40, rec.sent.stream().map(Mail::to).distinct().count());
  }
}
