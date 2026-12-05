package app.galla.printing;
import app.galla.printing.AgentDtos.*;
import java.util.List;
import java.util.UUID;

public interface PrintAgentService {
  AgentCreated create(UUID tenant, UUID user, AgentIn in);
  List<AgentView> list(UUID tenant, UUID outlet);
  AgentView setActive(UUID tenant, UUID user, UUID id, boolean active);
  List<JobView> jobs(UUID tenant, UUID outlet);
  void retry(UUID tenant, UUID user, UUID job);
  /** The agent's heartbeat and work pickup in one call. Unknown or switched-off tokens get 401. */
  List<AgentJob> poll(String token);
  void result(String token, UUID job, JobResult r);
}
