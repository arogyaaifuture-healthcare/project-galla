package app.galla.integration;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Views of the online-order inbox (plan 27.A). Money and quantities are strings, as everywhere else in the API. */
public final class InboxDtos {
  private InboxDtos() {}
  /** {@code mapping} is MAPPED, IGNORED or UNMAPPED, worked out when the order is read. */
  public record LineView(String externalItemId, String externalVariantId, String name, String quantity, String unitPrice, String mapping) {}
  public record OrderView(UUID id, UUID accountId, String accountName, String provider, String externalOrderId, String status, Instant receivedAt, Instant acceptBy, Instant acceptedAt,
      boolean autoAccepted, String paymentMode, String providerOrderTotal, String note, String rejectReason, String cancelReason, UUID orderId, List<LineView> lines, long version) {}
  public record EventView(long id, String direction, String status, Instant occurredAt, UUID actorUserId) {}
  public record InboxDetail(OrderView order, List<EventView> events) {}
  /** Staff move an accepted order along: PREPARING, READY or HANDED_OVER. The platform is told through the outbound queue. */
  public record StatusIn(@jakarta.validation.constraints.NotNull @jakarta.validation.constraints.Pattern(regexp = "PREPARING|READY|HANDED_OVER") String status) {}
  public record RejectIn(@NotBlank @Size(max = 200) String reason) {}
}
