package app.galla.integration;
import java.util.UUID;

/** Asks for something to be sent to a platform. The send happens later, by the worker, with retries; the caller never waits for the platform. */
public interface OutboundQueue {
  /**
   * Queues an action once. The same {@code dedupeKey} queues nothing a second time. Nothing is queued for a provider that has no adapter yet,
   * so a store of a not-yet-connected platform does not collect jobs that could never be sent.
   */
  void enqueue(UUID tenantId, UUID accountId, String jobType, UUID externalOrderId, String payloadJson, String dedupeKey);
}
