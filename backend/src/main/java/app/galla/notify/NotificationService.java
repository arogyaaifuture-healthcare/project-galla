package app.galla.notify;
import java.util.Map;
import java.util.UUID;
public interface NotificationService {
  /** Queues one email to every active owner of the restaurant. Returns how many were queued (0 if the same notice was already queued). */
  int emailOwners(UUID tenantId, String templateCode, Map<String, String> vars, String dedupeBase);
  /** Queues one email to each of these addresses. Returns how many were queued (0 if the same notice was already queued). */
  int emailAddresses(UUID tenantId, java.util.Collection<String> recipients, String templateCode, Map<String, String> vars, String dedupeBase);
  /** Queues one email to every active super admin (platform user). {@code tenantId} is the restaurant the notice is about. Returns how many were queued. */
  int emailPlatformAdmins(UUID tenantId, String templateCode, Map<String, String> vars, String dedupeBase);
  /** The latest emails (newest first) with their delivery state, for the platform team's email log. */
  java.util.List<OutboxRepository.LogRow> mailLog(int limit);
  /** How many emails of the last 30 days are in each state (PENDING, SENDING, SENT, FAILED). */
  Map<String, Integer> mailCounts();
  /** Tries a FAILED email again. False if it was not failed. */
  boolean retryMail(UUID id);
  /** Sends everything that is due. Returns how many were delivered. Safe to run on several servers at once. */
  int dispatchDue();
}
