package app.galla.guestorder;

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

/** Keeps a guest page from being hammered or used to flood a kitchen: counts per key (caller address or table) in a sliding window, in memory. */
@Component
public class GuestOrderRateLimit {
  static final int MAX_KEYS = 20_000;
  private final Clock clock; private final Map<String, Deque<Instant>> seen = new ConcurrentHashMap<>();
  GuestOrderRateLimit(Clock clock) { this.clock = clock; }
  public void check(String key, int max, Duration window) {
    var now = clock.instant(); var from = now.minus(window);
    if (seen.size() > MAX_KEYS) seen.entrySet().removeIf(e -> e.getValue().isEmpty() || e.getValue().peekLast().isBefore(now.minus(Duration.ofHours(1))));
    var q = seen.computeIfAbsent(key, k -> new ArrayDeque<>());
    synchronized (q) {
      while (!q.isEmpty() && q.peekFirst().isBefore(from)) q.pollFirst();
      if (q.size() >= max) throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_ATTEMPTS", "Too many requests. Please wait a few minutes or ask the staff.");
      q.addLast(now);
    }
  }
}
