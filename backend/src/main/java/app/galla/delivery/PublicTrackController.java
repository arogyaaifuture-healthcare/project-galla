package app.galla.delivery;

import app.galla.common.ApiException;
import app.galla.delivery.DeliveryDtos.TrackView;
import app.galla.subscription.AllowedWhenInactive;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** The page a customer opens from the tracking link. No sign-in; the long random link is the key, and looks are limited per caller. */
@RestController @RequestMapping("/api/v1/public")
class PublicTrackController {
  static final int PER_MINUTE = 60, MAX_CALLERS = 10_000;
  private final DeliveryService svc; private final Clock clock; private final Map<String, Deque<Instant>> seen = new ConcurrentHashMap<>();
  PublicTrackController(DeliveryService svc, Clock clock) { this.svc = svc; this.clock = clock; }

  @AllowedWhenInactive @GetMapping("/track/{token}")
  ResponseEntity<TrackView> track(@PathVariable String token, HttpServletRequest req) {
    String caller = req.getHeader("CF-Connecting-IP");
    if (caller == null || caller.isBlank()) { String f = req.getHeader("X-Forwarded-For"); caller = f != null && !f.isBlank() ? f.split(",")[0].trim() : req.getRemoteAddr(); }
    check(caller);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Robots-Tag", "noindex, nofollow").header("Referrer-Policy", "no-referrer").body(svc.track(token));
  }

  private void check(String caller) {
    var now = clock.instant(); var from = now.minus(Duration.ofMinutes(1));
    if (seen.size() > MAX_CALLERS) seen.entrySet().removeIf(e -> e.getValue().isEmpty() || e.getValue().peekLast().isBefore(from));
    var q = seen.computeIfAbsent(caller == null || caller.isBlank() ? "?" : caller, k -> new ArrayDeque<>());
    synchronized (q) {
      while (!q.isEmpty() && q.peekFirst().isBefore(from)) q.pollFirst();
      if (q.size() >= PER_MINUTE) throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_ATTEMPTS", "Too many requests. Please wait a minute and try again.");
      q.addLast(now);
    }
  }
}
