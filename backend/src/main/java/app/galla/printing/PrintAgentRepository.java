package app.galla.printing;
import app.galla.printing.AgentDtos.*;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PrintAgentRepository {
  record AgentRef(UUID id, UUID tenantId, UUID outletId) {}
  AgentView insert(UUID tenant, UUID outlet, String name, String tokenHash);
  List<AgentView> list(UUID tenant, UUID outlet, Instant onlineSince);
  Optional<AgentView> setActive(UUID tenant, UUID id, boolean active, Instant onlineSince);
  /** Active agent for a token hash, or empty. */
  Optional<AgentRef> byTokenHash(String tokenHash);
  void touch(UUID agent, Instant now);
  /** Claims up to {@code limit} jobs: pending ones, and ones claimed longer ago than {@code staleBefore} (the agent died mid-print). Gives up after {@code maxAttempts}. */
  List<AgentJob> claim(UUID agent, int limit, int maxAttempts, Instant staleBefore, Instant now);
  /** Records the outcome of a claimed job. Returns false if the job is not this agent's claimed job. */
  boolean complete(UUID agent, UUID job, boolean ok, String error, int maxAttempts, Instant now);
  List<JobView> jobs(UUID tenant, UUID outlet, int limit);
  boolean retry(UUID tenant, UUID job);
}
