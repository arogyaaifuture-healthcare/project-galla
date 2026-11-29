package app.galla.idempotency;

import java.util.Optional;
import java.util.UUID;

/** Port: durable record of idempotent requests, keyed by (key, user, endpoint). */
public interface IdempotencyStore {
  record Stored(String requestHash, int status, String body) {}
  /** Atomically claims the key. Returns true if this caller owns it, false if a record already exists. */
  boolean claim(String key, UUID user, String endpoint, String requestHash);
  Optional<Stored> find(String key, UUID user, String endpoint);
  void complete(String key, UUID user, String endpoint, int status, String body);
  void release(String key, UUID user, String endpoint);
  /** Removes records older than the retention window (24 h). */
  int purgeOlderThanHours(int hours);
}
