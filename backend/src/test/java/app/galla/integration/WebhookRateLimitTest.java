package app.galla.integration;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import app.galla.common.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class WebhookRateLimitTest {
  /** A clock the test can move. */
  static final class Moving extends Clock {
    Instant now = Instant.parse("2026-12-29T10:00:00Z");
    @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
    @Override public Clock withZone(java.time.ZoneId z) { return this; }
    @Override public Instant instant() { return now; }
  }
  @Test void stopsAnAccountAfterItsCallsAndFreesItAfterAMinute() {
    var c = new Moving(); var l = new WebhookRateLimit(c);
    for (int i = 0; i < WebhookRateLimit.PER_MINUTE; i++) l.check("a");
    assertThrows(ApiException.class, () -> l.check("a"));
    assertDoesNotThrow(() -> l.check("b"));
    c.now = c.now.plus(Duration.ofSeconds(61));
    assertDoesNotThrow(() -> l.check("a"));
  }
}
