package app.galla.kitchen;

import app.galla.kitchen.KitchenDtos.Board;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import org.springframework.stereotype.Component;

/**
 * Live kitchen screens: a screen asks "tell me when the board is no longer {since}" and the server answers the moment it changes
 * (checked about once a second, shared between all screens of an outlet), or after {@code maxMillis} with "no change".
 * It compares the board itself, so every way an order can change (new ticket, bump, cancel, move, offline sync) is seen without hooks.
 * Holds a request thread while waiting, so the number of waiting screens is capped; over the cap the screen falls back to plain refreshing.
 */
@Component
class KitchenWatch {
  static final int MAX_WAITING = 60;
  private static final long CHECK_NANOS = 1_000_000_000L, STEP_MS = 1000;
  record Key(UUID tenant, UUID outlet) {}
  record Snap(String hash, Board board, long atNanos) {}
  /** {@code board} is null when nothing changed. */
  record Change(String hash, Board board) {}

  private final KitchenService kitchen;
  private final Semaphore slots = new Semaphore(MAX_WAITING);
  private final ConcurrentHashMap<Key, Snap> snaps = new ConcurrentHashMap<>();
  KitchenWatch(KitchenService kitchen) { this.kitchen = kitchen; }

  /** Null when too many screens are already waiting (the caller then answers 429). */
  Change await(UUID tenant, UUID outlet, String since, long maxMillis) throws InterruptedException {
    var key = new Key(tenant, outlet);
    var first = current(key, true);
    if (since == null || !since.equals(first.hash())) return new Change(first.hash(), first.board());
    if (!slots.tryAcquire()) return null;
    try {
      long deadline = System.nanoTime() + maxMillis * 1_000_000L;
      while (System.nanoTime() < deadline) {
        Thread.sleep(STEP_MS);
        var s = current(key, false);
        if (!s.hash().equals(since)) return new Change(s.hash(), s.board());
      }
      return new Change(since, null);
    } finally { slots.release(); evict(); }
  }

  private Snap current(Key key, boolean forceFresh) {
    var old = snaps.get(key);
    long now = System.nanoTime();
    if (old != null && !forceFresh && now - old.atNanos() < CHECK_NANOS) return old;
    var b = kitchen.board(key.tenant(), key.outlet());
    var s = new Snap(Integer.toHexString(b.stations().hashCode()), b, System.nanoTime());
    snaps.put(key, s);
    return s;
  }
  private void evict() {
    if (snaps.size() < 200) return;
    long now = System.nanoTime();
    snaps.entrySet().removeIf(e -> now - e.getValue().atNanos() > 60 * CHECK_NANOS);
  }
}
