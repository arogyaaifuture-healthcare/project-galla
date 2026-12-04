package app.galla.kitchen;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The read-only kitchen board (plan S8): one column per station, one card per KOT that has not been paid or cancelled yet. */
public final class KitchenDtos {
  private KitchenDtos() {}
  public record Item(String name, String quantity, String notes, List<String> modifiers) {}
  /** {@code level} is NORMAL, WARN or LATE, from the age of the card and the station's limits. */
  public record Card(UUID kotId, int kotNo, UUID orderId, int orderNo, String orderType, String tableName, Instant sentAt, long ageMinutes, String level, List<Item> items) {}
  public record Station(UUID id, String name, int warnMinutes, int lateMinutes, List<Card> cards) {}
  public record Board(Instant serverTime, List<Station> stations) {}
}
