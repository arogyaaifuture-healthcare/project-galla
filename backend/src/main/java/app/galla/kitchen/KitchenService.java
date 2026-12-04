package app.galla.kitchen;
import app.galla.kitchen.KitchenDtos.Board;
import java.util.UUID;

public interface KitchenService {
  /** What the kitchen has to cook right now, by station. */
  Board board(UUID tenant, UUID outlet);
}
