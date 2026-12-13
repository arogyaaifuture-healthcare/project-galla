package app.galla.whatsapp;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Storage port for automatic WhatsApp messages. */
public interface WhatsappMessageRepository {
  record Due(UUID id, UUID tenantId, UUID billId, String phone, List<String> params, int attempts) {}
  record Row(UUID id, String status, String phoneMasked, int attempts, String lastError, Instant createdAt, Instant sentAt) {}
  record OutletTz(String timezone, String name, String currencySymbol) {}
  /** Empty when this bill was already queued or sent to this number. */
  Optional<UUID> enqueue(UUID tenant, UUID outlet, UUID bill, String phone, List<String> params, UUID user);
  /** Takes up to {@code limit} due messages and leases them for 5 minutes. */
  List<Due> claimDue(int limit);
  void markSent(UUID id, String providerId, Instant now);
  void markRetry(UUID id, String error, Instant next);
  void markFailed(UUID id, String error);
  /** Moves a message forward (SENT, DELIVERED, READ) or to FAILED, never backwards. Returns false when the id is unknown. */
  boolean applyStatus(String providerId, String status, String error);
  List<Row> forBill(UUID tenant, UUID bill);
  boolean autoSend(UUID tenant, UUID outlet);
  boolean setAutoSend(UUID tenant, UUID outlet, boolean on);
  Optional<UUID> outletOfBill(UUID tenant, UUID bill);
  Optional<OutletTz> outletFacts(UUID tenant, UUID outlet);
}
