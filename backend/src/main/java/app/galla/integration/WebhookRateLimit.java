package app.galla.integration;
import app.galla.common.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Keeps one noisy or hostile caller from flooding the public order address. At most 120 calls a minute for each integration account
 * (a busy restaurant gets a few orders a minute). Counted in memory on one server, so a restart simply starts counting again.
 */
@Component
class WebhookRateLimit {
  static final int PER_MINUTE = 120, MAX_KEYS = 10_000; static final Duration WINDOW = Duration.ofMinutes(1);
  private final Clock clock; private final Map<String, Deque<Instant>> hits = new ConcurrentHashMap<>();
  WebhookRateLimit(Clock clock) { this.clock = clock; }

  /** Counts this call and throws 429 when the account has already used its calls for the last minute. */
  void check(String key) {
    var now = clock.instant(); var from = now.minus(WINDOW);
    if (hits.size() > MAX_KEYS) hits.entrySet().removeIf(e -> { synchronized (e.getValue()) { return e.getValue().isEmpty() || e.getValue().peekLast().isBefore(from); } });
    var q = hits.computeIfAbsent(key, k -> new ArrayDeque<>());
    synchronized (q) {
      while (!q.isEmpty() && q.peekFirst().isBefore(from)) q.pollFirst();
      if (q.size() >= PER_MINUTE) throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_REQUESTS", "Too many requests. Try again in a minute.");
      q.addLast(now);
    }
  }
}
