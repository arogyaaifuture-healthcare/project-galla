package app.galla.offline;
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
 * Slows down guessing on the public pairing address. The code is 50 bits and single-use, so guessing cannot work anyway; this is a second wall.
 * Limits wrong codes per caller (20 in 10 minutes) and in total (300 in 10 minutes), in memory, so a restart simply starts counting again.
 */
@Component
class PairRateLimit {
  static final int PER_CALLER = 20, IN_TOTAL = 300, MAX_CALLERS = 10_000; static final Duration WINDOW = Duration.ofMinutes(10);
  private final Clock clock; private final Map<String, Deque<Instant>> byCaller = new ConcurrentHashMap<>(); private final Deque<Instant> total = new ArrayDeque<>();
  PairRateLimit(Clock clock) { this.clock = clock; }

  /** Throws when this caller (or everyone together) has already failed too often. A successful pairing never counts. */
  void check(String caller) {
    var from = clock.instant().minus(WINDOW);
    synchronized (total) {
      while (!total.isEmpty() && total.peekFirst().isBefore(from)) total.pollFirst();
      if (total.size() >= IN_TOTAL) throw tooMany();
      var q = byCaller.get(key(caller)); if (q == null) return;
      while (!q.isEmpty() && q.peekFirst().isBefore(from)) q.pollFirst();
      if (q.size() >= PER_CALLER) throw tooMany();
    }
  }
  /** Remembers a wrong code. */
  void failed(String caller) {
    var now = clock.instant(); var from = now.minus(WINDOW);
    synchronized (total) {
      if (byCaller.size() > MAX_CALLERS) byCaller.entrySet().removeIf(e -> e.getValue().isEmpty() || e.getValue().peekLast().isBefore(from));
      byCaller.computeIfAbsent(key(caller), k -> new ArrayDeque<>()).addLast(now); total.addLast(now);
    }
  }
  private static String key(String caller) { return caller == null || caller.isBlank() ? "unknown" : caller; }
  private static ApiException tooMany() { return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_ATTEMPTS", "Too many pairing attempts. Wait a few minutes and try again."); }
}
