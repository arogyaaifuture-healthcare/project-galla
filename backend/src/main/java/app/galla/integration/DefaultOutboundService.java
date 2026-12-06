package app.galla.integration;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * The outbound queue and its worker. A platform call is never made inside a database transaction or while a customer-facing request waits:
 * requests only queue a job; {@link #runDue()} claims jobs (a row lock, so several servers do not double-send), calls the adapter, and records the result.
 */
@Service
class DefaultOutboundService implements OutboundQueue, OutboundService {
  private static final Logger LOG = LoggerFactory.getLogger(DefaultOutboundService.class);
  static final int BATCH = 20; static final int MAX_ATTEMPTS = 8; static final Duration STUCK = Duration.ofMinutes(5);
  /** What the order history shows once a job has been delivered. */
  private static final Map<String, String> SHOWN_AS = Map.of("ACCEPT", "ACCEPTED", "REJECT", "REJECTED", "ACK_CANCEL", "CANCELLED", "MARK_PREPARING", "PREPARING", "MARK_READY", "READY", "HANDOVER", "HANDED_OVER");
  private final OutboundRepository repo; private final OrderInboxRepository inbox; private final AdapterRegistry adapters; private final IntegrationSecretBox box; private final Clock clock;
  DefaultOutboundService(OutboundRepository repo, OrderInboxRepository inbox, AdapterRegistry adapters, IntegrationSecretBox box, Clock clock) {
    this.repo = repo; this.inbox = inbox; this.adapters = adapters; this.box = box; this.clock = clock;
  }

  @Override public void enqueue(UUID tenantId, UUID accountId, String jobType, UUID externalOrderId, String payloadJson, String dedupeKey) {
    var provider = repo.provider(accountId);
    if (provider.isEmpty() || adapters.find(provider.get()).isEmpty()) return;
    repo.enqueue(tenantId, accountId, jobType, externalOrderId, payloadJson, dedupeKey);
  }

  @Override public int runDue() {
    var jobs = repo.claimDue(BATCH, clock.instant(), STUCK);
    for (var job : jobs) {
      try { send(job); }
      catch (RuntimeException e) { LOG.warn("Outbound job {} failed unexpectedly: {}", job.id(), e.toString()); fail(job, "Unexpected error", true); }
    }
    return jobs.size();
  }

  private void send(OutboundRepository.Job job) {
    var dest = repo.destination(job.accountId(), job.externalOrderId());
    if (dest.isEmpty()) { repo.markFailed(job.id(), "The integration account no longer exists"); return; }
    var d = dest.get();
    if ("DISABLED".equals(d.status())) { repo.markFailed(job.id(), "The store is switched off"); return; }
    var adapter = adapters.find(d.provider());
    if (adapter.isEmpty()) { repo.markFailed(job.id(), "No connection for this platform"); return; }
    String credentials;
    try { credentials = box.decrypt(d.credentialsEncrypted()); }
    catch (RuntimeException e) { fail(job, "The stored access details cannot be read", false); return; }
    try { adapter.get().send(new OutboundCall(job.jobType(), d.storeId(), d.platformOrderId(), job.payload()), credentials); }
    catch (PlatformException e) { fail(job, e.getMessage(), e.retryable()); return; }
    repo.markSent(job.id(), clock.instant());
    repo.accountOk(job.accountId(), clock.instant());
    var shown = SHOWN_AS.get(job.jobType());
    if (shown != null && job.externalOrderId() != null) inbox.addEvent(job.tenantId(), job.externalOrderId(), "OUTBOUND", shown, null, null, null);
  }

  private void fail(OutboundRepository.Job job, String why, boolean retryable) {
    var text = why == null ? "Failed" : why.length() > 300 ? why.substring(0, 300) : why;
    repo.accountError(job.accountId(), text);
    if (!retryable || job.attempts() >= MAX_ATTEMPTS) { repo.markFailed(job.id(), text); return; }
    var wait = Math.min(3600L, 30L << Math.min(job.attempts() - 1, 7));
    repo.markRetry(job.id(), clock.instant().plusSeconds(wait), text);
  }
}
