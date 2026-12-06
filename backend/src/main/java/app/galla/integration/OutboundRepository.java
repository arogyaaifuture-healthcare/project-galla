package app.galla.integration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Port for the outbound job queue ({@code integration_sync_jobs}). */
interface OutboundRepository {
  record Job(UUID id, UUID tenantId, UUID accountId, String jobType, UUID externalOrderId, String payload, int attempts) {}
  /** Where a job goes: the account's provider, store and encrypted credentials, and the platform's own id of the order. */
  record Destination(String provider, String status, String storeId, String credentialsEncrypted, String platformOrderId) {}

  Optional<String> provider(UUID accountId);
  /** False when the same dedupe key was queued before. */
  boolean enqueue(UUID tenantId, UUID accountId, String jobType, UUID externalOrderId, String payloadJson, String dedupeKey);
  /** Takes up to {@code limit} due jobs for this server (others skip them) and counts the attempt. A job left SENDING for longer than {@code stuckFor} is taken again. */
  java.util.List<Job> claimDue(int limit, Instant now, java.time.Duration stuckFor);
  Optional<Destination> destination(UUID accountId, UUID externalOrderId);
  void markSent(UUID jobId, Instant now);
  void markRetry(UUID jobId, Instant next, String error);
  void markFailed(UUID jobId, String error);
  void accountOk(UUID accountId, Instant now);
  void accountError(UUID accountId, String error);
}
