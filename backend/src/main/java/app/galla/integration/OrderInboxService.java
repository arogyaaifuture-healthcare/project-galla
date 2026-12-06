package app.galla.integration;
import app.galla.integration.InboxDtos.*;
import java.util.List;
import java.util.UUID;

public interface OrderInboxService {
  /** Outcome of handing the inbox a provider event. */
  enum EventResult { APPLIED, NO_CHANGE, DUPLICATE_EVENT, UNKNOWN_ORDER, ILLEGAL_TRANSITION }
  record Received(UUID id, boolean created, String status) {}

  /** Stores an order from a platform and decides what happens next. Replays are harmless. Used by webhook and polling adapters. */
  Received receive(UUID accountId, InboundOrder order);
  /** Applies a status change the platform reported (for example a cancel). Replays of the same provider event id do nothing. */
  EventResult applyProviderStatus(UUID accountId, String externalOrderId, ExternalStatus to, String providerEventId, String reason);

  /** A person accepts a mapped order: it becomes a delivery order in the kitchen. Accepting twice returns the same result. */
  OrderView accept(UUID tenantId, UUID userId, UUID id);
  /** Staff mark an accepted order PREPARING, READY or HANDED_OVER. Same step twice is fine; a step the order cannot take is refused. */
  OrderView progress(UUID tenantId, UUID userId, UUID id, ExternalStatus to);
  /** Checks the waiting orders of an account against the current mappings: NEEDS_MAPPING becomes MAPPED when everything is mapped, and back. Returns how many changed. */
  int reevaluate(UUID accountId);

  List<OrderView> orders(UUID tenantId, UUID outletId, String status);
  InboxDetail detail(UUID tenantId, UUID id);
  OrderView reject(UUID tenantId, UUID userId, UUID id, String reason);
}
