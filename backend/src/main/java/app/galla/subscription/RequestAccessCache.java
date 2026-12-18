package app.galla.subscription;

import app.galla.subscription.SubscriptionDtos.Access;
import app.galla.user.UserRepository;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Every signed-in request checks "is this user still active" and "is the subscription valid", two queries before the real work.
 * With {@code galla.access-cache-seconds} above 0 those answers are reused for that many seconds, which removes most of that load.
 * The default is 0 (off, every request asks the database), so behaviour is unchanged until the operator chooses a delay;
 * with it on, a disabled user or an expired subscription is noticed within that many seconds.
 */
@Component
public class RequestAccessCache {
  private static final int MAX_ENTRIES = 20_000;
  private record Hit<T>(T value, long atMillis) {}
  private final UserRepository users; private final SubscriptionService subscriptions; private final Clock clock; private final long ttlMillis;
  private final Map<UUID, Hit<UserRepository.Gate>> gates = new ConcurrentHashMap<>();
  private final Map<UUID, Hit<Access>> accesses = new ConcurrentHashMap<>();

  RequestAccessCache(UserRepository users, SubscriptionService subscriptions, Clock clock, @Value("${galla.access-cache-seconds:0}") int seconds) {
    this.users = users; this.subscriptions = subscriptions; this.clock = clock; this.ttlMillis = Math.max(0, Math.min(seconds, 60)) * 1000L;
  }

  public UserRepository.Gate gate(UUID userId) {
    if (ttlMillis == 0) return users.gate(userId);
    return cached(gates, userId, () -> users.gate(userId));
  }

  public Access access(UUID tenantId) {
    if (ttlMillis == 0) return subscriptions.access(tenantId);
    return cached(accesses, tenantId, () -> subscriptions.access(tenantId));
  }

  private <T> T cached(Map<UUID, Hit<T>> map, UUID key, java.util.function.Supplier<T> load) {
    long now = clock.millis();
    var hit = map.get(key);
    if (hit != null && now - hit.atMillis() < ttlMillis) return hit.value();
    if (map.size() > MAX_ENTRIES) map.entrySet().removeIf(e -> now - e.getValue().atMillis() >= ttlMillis);
    T v = load.get();
    map.put(key, new Hit<>(v, now));
    return v;
  }
}
