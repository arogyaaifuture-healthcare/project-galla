package app.galla.coupons;

import app.galla.common.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Stops code guessing: after a user types too many codes that do not exist in a minute (default 10), further tries wait. Right codes never count, so repeated previews are fine. */
@Component
class CouponRateLimit {
  static final int MAX_CALLERS = 10_000; static final Duration WINDOW = Duration.ofMinutes(1);
  private final Clock clock; private final int perMinute; private final Map<String, Deque<Instant>> misses = new ConcurrentHashMap<>();
  CouponRateLimit(Clock clock, @Value("${galla.coupon.wrong-codes-per-min:10}") int perMinute) { this.clock = clock; this.perMinute = Math.max(1, perMinute); }
  private void trim(Deque<Instant> q, Instant from) { while (!q.isEmpty() && q.peekFirst().isBefore(from)) q.pollFirst(); }
  /** Throws 429 when this caller has already missed too often in the last minute. */
  void ensureAllowed(String caller) {
    var q = misses.get(caller); if (q == null) return;
    synchronized (q) {
      trim(q, clock.instant().minus(WINDOW));
      if (q.size() >= perMinute) throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_ATTEMPTS", "Too many wrong coupon codes. Please wait a minute and try again.");
    }
  }
  void miss(String caller) {
    var now = clock.instant(); var from = now.minus(WINDOW);
    if (misses.size() > MAX_CALLERS) misses.entrySet().removeIf(e -> e.getValue().isEmpty() || e.getValue().peekLast().isBefore(from));
    var q = misses.computeIfAbsent(caller, k -> new ArrayDeque<>());
    synchronized (q) { trim(q, from); q.addLast(now); }
  }
}
