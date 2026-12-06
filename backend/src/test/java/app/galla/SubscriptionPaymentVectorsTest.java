package app.galla;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import app.galla.subscription.SubscriptionPolicy;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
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

/** Subscription vectors S4, S4b, S5, S5b, S12 (payment continuity) through the real API; the pure rules are in SubscriptionVectorsTest. */
@SpringBootTest @AutoConfigureMockMvc
class SubscriptionPaymentVectorsTest extends IntegrationBase {
  @Autowired MockMvc mvc; @Autowired ObjectMapper om; @Autowired JdbcTemplate jdbc;
  static final AtomicInteger N = new AtomicInteger();
  String json(Object o) throws Exception { return om.writeValueAsString(o); }
  JsonNode body(org.springframework.test.web.servlet.MvcResult r) throws Exception { return om.readTree(r.getResponse().getContentAsString()); }
  record Acct(String auth, UUID tenant) {}

  @BeforeEach void defaults() {
    jdbc.update("update plans set price_monthly=500, price_yearly=5000 where code='STANDARD'");
    jdbc.update("update platform_settings set value='LOCKED' where key='expired_access_mode'");
    jdbc.update("update platform_settings set value='7' where key='invoice_lead_days'");
  }
  @org.junit.jupiter.api.AfterEach void resetLeadTime() { jdbc.update("update platform_settings set value='7' where key='invoice_lead_days'"); }
  Acct register() throws Exception {
    var r = mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("restaurantName", "R", "ownerName", "O", "email", "vec" + N.incrementAndGet() + "@x.io", "password", "correct-horse-1")))).andExpect(status().isOk()).andReturn();
    var b = body(r); return new Acct("Bearer " + b.get("accessToken").asText(), UUID.fromString(b.at("/user/tenantId").asText()));
  }
  JsonNode invoice(Acct a, String cycle) throws Exception {
    return body(mvc.perform(post("/api/v1/subscription/invoices").header("Authorization", a.auth()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("cycle", cycle)))).andExpect(status().is2xxSuccessful()).andReturn());
  }
  /** Puts the subscription in a paid, ACTIVE state whose month started {@code monthsAgo} months + {@code extraDays} days ago, so "now" is that many days past the period end. */
  void paidUntil(Acct a, int daysPastEnd) {
    jdbc.update("""
      update subscriptions set status='ACTIVE', billing_cycle='MONTHLY', trial_ends_at = now() - interval '40 days',
        billing_anchor_at = date_trunc('second', now() - make_interval(days => ?) - interval '1 month'), period_number = 0,
        current_period_start = date_trunc('second', now() - make_interval(days => ?) - interval '1 month'), current_period_end = date_trunc('second', now() - make_interval(days => ?) - interval '1 month') + interval '1 month', grace_days = 7
      where tenant_id = ?""", daysPastEnd, daysPastEnd, daysPastEnd, a.tenant());
  }
  Instant ts(JsonNode n, String f) { return Instant.parse(n.get(f).asText()); }
  Instant col(Acct a, String c) { return jdbc.queryForObject("select " + c + " from subscriptions where tenant_id=?", java.sql.Timestamp.class, a.tenant()).toInstant(); }

  @Test void s4_renewingInGraceContinuesTheSamePeriodWithNoGapAndNoFreeDays() throws Exception {
    var a = register(); paidUntil(a, 2);                     // 2 days past the end: inside the 7-day grace
    Instant oldEnd = col(a, "current_period_end"), anchor = col(a, "billing_anchor_at");
    var inv = invoice(a, "MONTHLY");
    assertEquals(oldEnd, ts(inv, "periodStart"));
    assertEquals(SubscriptionPolicy.addCycles(anchor, "MONTHLY", 2), ts(inv, "periodEnd"));
  }
  @Test void s4b_renewingEarlyInTheLastDaysAlsoContinues() throws Exception {
    var a = register(); paidUntil(a, -3);                    // 3 days before the end: inside the 7-day renewal window
    Instant oldEnd = col(a, "current_period_end");
    assertEquals(oldEnd, ts(invoice(a, "MONTHLY"), "periodStart"));
  }
  @Test void renewalAvailabilityMatchesTheConfiguredLeadTime() throws Exception {
    var early = register(); paidUntil(early, -10);
    jdbc.update("update platform_settings set value='14' where key='invoice_lead_days'");
    mvc.perform(get("/api/v1/subscription").header("Authorization", early.auth())).andExpect(status().isOk()).andExpect(jsonPath("$.renewalAvailable").value(true));
    invoice(early, "MONTHLY");
    var later = register(); paidUntil(later, -5);
    jdbc.update("update platform_settings set value='3' where key='invoice_lead_days'");
    mvc.perform(get("/api/v1/subscription").header("Authorization", later.auth())).andExpect(status().isOk()).andExpect(jsonPath("$.renewalAvailable").value(false));
    mvc.perform(post("/api/v1/subscription/invoices").header("Authorization", later.auth()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("cycle", "MONTHLY"))))
        .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TOO_EARLY"));
  }
  @Test void s5_afterSuspensionTheNewPeriodStartsNow() throws Exception {
    var a = register(); paidUntil(a, 20);                    // 20 days past the end: grace is over
    Instant before = Instant.now();
    var inv = invoice(a, "MONTHLY");
    Instant start = ts(inv, "periodStart");
    assertTrue(!start.isBefore(before.minusSeconds(60)) && !start.isAfter(Instant.now().plusSeconds(60)), "new period starts at about now, not at the old end: " + start);
    assertEquals(SubscriptionPolicy.addCycles(start, "MONTHLY", 1), ts(inv, "periodEnd"));
  }
  @Test void retryingTheSamePeriodAfterSuspensionKeepsTheOriginalInvoice() throws Exception {
    var a = register(); paidUntil(a, 20);
    var original = invoice(a, "MONTHLY");
    var retry = invoice(a, "MONTHLY");
    assertEquals(original.get("id"), retry.get("id"));
    assertEquals(original.get("periodStart"), retry.get("periodStart"));
    assertEquals(1, jdbc.queryForObject("select count(*) from subscription_invoices where tenant_id=?", Integer.class, a.tenant()));
  }
  @Test void s5b_firstPaymentDuringTheTrialStartsWhenTheTrialEnds() throws Exception {
    var a = register();
    Instant trialEnd = col(a, "trial_ends_at");
    var inv = invoice(a, "YEARLY");
    assertEquals(trialEnd, ts(inv, "periodStart"));
    assertEquals(SubscriptionPolicy.addCycles(trialEnd, "YEARLY", 1), ts(inv, "periodEnd"));
  }
  @Test void s12_firstPaymentInGraceAfterAnUnpaidTrialIsAnchoredAtTheTrialEnd() throws Exception {
    var a = register();
    jdbc.update("update subscriptions set trial_ends_at = date_trunc('second', now() - interval '3 days') where tenant_id=?", a.tenant());   // trial ended 3 days ago, still in grace
    Instant trialEnd = col(a, "trial_ends_at");
    var inv = invoice(a, "MONTHLY");
    assertEquals(trialEnd, ts(inv, "periodStart"));
    assertEquals(SubscriptionPolicy.addCycles(trialEnd, "MONTHLY", 1), ts(inv, "periodEnd"));
  }
}
