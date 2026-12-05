package app.galla.kitchen;
import app.galla.kitchen.KitchenDtos.Board;
import java.util.UUID;

public interface KitchenService {
  /** What the kitchen has to cook right now, by station. */
  /** Moves one line (forward one step, NEW to READY, or back one step). */
  KitchenDtos.Moved setStatus(UUID tenant, UUID user, UUID itemId, String to);
  /** Moves every active line of the ticket one step forward; lines already served stay. */
  KitchenDtos.Moved bump(UUID tenant, UUID user, UUID kotId);
  Board board(UUID tenant, UUID outlet);
}
