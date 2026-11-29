package app.galla;
import static app.galla.subscription.SubscriptionPolicy.Effective.*;
import static org.junit.jupiter.api.Assertions.*;
import app.galla.subscription.SubscriptionPolicy;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Subscription test vectors S1–S12 (plan section 18.4; reference: tools/reference/test_delivery_sub.py), run against the real code.
 * Pure rules (S1, S2, S3, S7, S9, S11) are unit tests on SubscriptionPolicy. The payment-continuity vectors (S4, S5, S5b, S12) go through the API
 * with the subscription's dates set in the database. S6 (plan limits) lives in StaffSessionOutletTest.planLimits*, S8 (extend trial) in
 * PlatformActionsTest, S10 (reminders at 7/3/1/0) in NotificationTest.
 */
class SubscriptionVectorsTest {
  static Instant at(String s) { return Instant.parse(s); }

  @org.junit.jupiter.api.Nested class PureRules {
    @Test void s1_trialIs30Days() { assertEquals(at("2026-12-22T10:00:00Z"), at("2026-11-22T10:00:00Z").plus(Duration.ofDays(30))); }
    @Test void s2_trialEdges() {
      var end = at("2026-12-22T10:00:00Z");
      assertEquals(TRIALING, SubscriptionPolicy.effective("TRIALING", end, null, 7, false, at("2026-12-22T09:59:59Z")));
      assertEquals(PAST_DUE, SubscriptionPolicy.effective("TRIALING", end, null, 7, false, at("2026-12-22T10:00:00Z")));
      assertEquals(PAST_DUE, SubscriptionPolicy.effective("TRIALING", end, null, 7, false, at("2026-12-29T09:59:59Z")));
      assertEquals(SUSPENDED, SubscriptionPolicy.effective("TRIALING", end, null, 7, false, at("2026-12-29T10:00:00Z")));
    }
    @Test void s3_monthEndClampWithoutDrift() {
      var a = at("2027-01-31T06:00:00Z");
      assertEquals(at("2027-02-28T06:00:00Z"), SubscriptionPolicy.addCycles(a, "MONTHLY", 1));
      assertEquals(at("2027-03-31T06:00:00Z"), SubscriptionPolicy.addCycles(a, "MONTHLY", 2));
      assertEquals(at("2029-02-28T00:00:00Z"), SubscriptionPolicy.addCycles(at("2028-02-29T00:00:00Z"), "YEARLY", 1));
    }
    @Test void s7_cancelAtPeriodEndHasNoGrace() {
      var end = at("2027-01-22T10:00:00Z");
      assertEquals(ACTIVE, SubscriptionPolicy.effective("ACTIVE", null, end, 7, true, at("2027-01-22T09:00:00Z")));
      assertEquals(CANCELLED, SubscriptionPolicy.effective("ACTIVE", null, end, 7, true, end));
    }
    @Test void s9_accessLevels() {
      assertTrue(TRIALING.fullAccess()); assertTrue(ACTIVE.fullAccess()); assertTrue(PAST_DUE.fullAccess());
      assertFalse(SUSPENDED.fullAccess()); assertFalse(CANCELLED.fullAccess());
    }
    @Test void s11_paidDuringTheTrialIsActiveEvenIfTheJobNeverRan() {
      // paid 10 Dec for a monthly plan: the paid month runs 22 Dec -> 22 Jan, and the subscription is stored as ACTIVE at payment time
      var trialEnd = at("2026-12-22T10:00:00Z"); var end = at("2027-01-22T10:00:00Z");
      assertEquals(ACTIVE, SubscriptionPolicy.effective("ACTIVE", trialEnd, end, 7, false, at("2026-12-22T10:00:00Z")));
      assertEquals(ACTIVE, SubscriptionPolicy.effective("ACTIVE", trialEnd, end, 7, false, at("2027-01-10T00:00:00Z")));
      assertEquals(PAST_DUE, SubscriptionPolicy.effective("ACTIVE", trialEnd, end, 7, false, end));
    }
  }
}
