package app.galla.integration;
import app.galla.integration.InboxDtos.EventView;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Port for the online-order inbox. */
interface OrderInboxRepository {
  record AccountRef(UUID id, UUID tenantId, UUID outletId, String provider, String displayName, String status, boolean autoAccept, int acceptSlaSeconds, boolean storeOpen) {}
  record OrderRow(UUID id, UUID tenantId, UUID outletId, UUID accountId, String provider, String accountName, String externalOrderId, String status, String payload, Instant receivedAt,
      Instant acceptBy, Instant acceptedAt, boolean autoAccepted, String rejectReason, String cancelReason, UUID orderId, String paymentMode, BigDecimal providerTotal, long version) {}

  /** What a mapping points to: a Galla item (and variant) for MAPPED, nothing for IGNORED. */
  record Target(String status, UUID menuItemId, UUID variantId) {}
  /** Mapping targets per item id and variant key (item id, a NUL character, variant key), for the given item ids of one account. */
  Map<String, Target> targets(UUID accountId, Collection<String> itemIds);
  /** Links the internal order and marks the order ACCEPTED, only if it is still MAPPED; false means someone else got there first. {@code by} is null for auto-accept. */
  boolean markAccepted(UUID id, UUID orderId, UUID by, boolean auto, Instant now);
  /** The oldest active owner of the tenant: the person on record for orders the system creates by itself. */
  Optional<UUID> tenantOwner(UUID tenantId);
  Optional<AccountRef> account(UUID accountId);
  /** The encrypted webhook secret of the account, when one was set. */
  Optional<String> webhookSecret(UUID accountId);
  /** A valid webhook arrived: remember when, clear any old error, and mark a PENDING account CONNECTED. */
  void markSeen(UUID accountId, java.time.Instant now);
  boolean outletBelongsToTenant(UUID tenantId, UUID outletId);
  /** Empty when the platform's order id was already stored for this account (a replay). */
  Optional<UUID> insertOrder(AccountRef a, String externalOrderId, String payloadJson, Instant now, Instant acceptBy, String paymentMode, BigDecimal providerTotal);
  Optional<OrderRow> byExternal(UUID accountId, String externalOrderId);
  Optional<OrderRow> order(UUID tenantId, UUID id);
  List<OrderRow> orders(UUID tenantId, UUID outletId, String status, int limit);
  /** Orders of the account that are NEEDS_MAPPING or MAPPED. */
  List<OrderRow> waiting(UUID accountId);
  /** Moves the order only if it is still in {@code from}; false means someone else got there first. */
  boolean move(UUID id, String from, String to, String rejectReason, String cancelReason);
  /** Moves every waiting order of the tenant whose deadline has passed to EXPIRED and returns their ids. */
  List<UUID> expireOverdue(UUID tenantId, Instant now);
  /** False when the same provider event id was already recorded for the order. */
  boolean addEvent(UUID tenantId, UUID orderId, String direction, String status, String providerEventId, String detailJson, UUID actorUserId);
  List<EventView> events(UUID tenantId, UUID orderId);
  /** Mapping status (MAPPED or IGNORED) per item id and variant key, for the given item ids of one account. Key: itemId, a NUL character, variantKey. */
  Map<String, String> mappingStates(UUID accountId, Collection<String> itemIds);
}
