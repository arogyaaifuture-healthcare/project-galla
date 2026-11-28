package app.galla.notify;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
/** Queue of messages waiting to be sent. A message is written in the same transaction as the event that caused it, so it is never lost and never sent for something that rolled back. */
public interface OutboxRepository {
  record Item(UUID id, UUID tenantId, String recipient, String templateCode, Map<String, String> payload, int attempts) {}
  /** False if a message with this dedupe key already exists (so repeating a job never repeats an email). */
  boolean enqueueEmail(UUID tenantId, String recipient, String templateCode, Map<String, String> payload, String dedupeKey);
  /** Takes up to {@code limit} due messages and leases them for 5 minutes; if a worker dies the lease runs out and another picks them up. */
  List<Item> claimDueEmails(int limit);
  void markSent(UUID id);
  void markRetry(UUID id, String error, Instant nextAttempt);
  void markFailed(UUID id, String error);
  String tenantName(UUID tenantId);
}
