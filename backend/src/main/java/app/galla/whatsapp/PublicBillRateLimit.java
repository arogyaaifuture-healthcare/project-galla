package app.galla.whatsapp;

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

/** Slows down guessing of bill links from one address: 60 looks per minute per caller, kept in memory. */
@Component
class PublicBillRateLimit {
  static final int PER_MINUTE = 60, MAX_CALLERS = 10_000; static final Duration WINDOW = Duration.ofMinutes(1);
  private final Clock clock; private final Map<String, Deque<Instant>> seen = new ConcurrentHashMap<>();
  PublicBillRateLimit(Clock clock) { this.clock = clock; }
  void check(String caller) {
    var now = clock.instant(); var from = now.minus(WINDOW);
    if (seen.size() > MAX_CALLERS) seen.entrySet().removeIf(e -> e.getValue().isEmpty() || e.getValue().peekLast().isBefore(from));
    var q = seen.computeIfAbsent(caller == null || caller.isBlank() ? "?" : caller, k -> new ArrayDeque<>());
    synchronized (q) {
      while (!q.isEmpty() && q.peekFirst().isBefore(from)) q.pollFirst();
      if (q.size() >= PER_MINUTE) throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_ATTEMPTS", "Too many requests. Please wait a minute and try again.");
      q.addLast(now);
    }
  }
}
