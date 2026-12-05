package app.galla.printing;
import app.galla.printing.AgentDtos.*;
import app.galla.subscription.AllowedWhenInactive;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** Called by the print agent program on the counter PC. No user is signed in: the agent proves itself with its own token in X-Agent-Token. */
@RestController @RequestMapping("/api/v1/agent")
public class AgentApiController {
  private final PrintAgentService agents;
  public AgentApiController(PrintAgentService agents) { this.agents = agents; }

  @AllowedWhenInactive @PostMapping("/poll")
  List<AgentJob> poll(@RequestHeader(value = "X-Agent-Token", required = false) String token) { return agents.poll(token); }
  @AllowedWhenInactive @PostMapping("/jobs/{id}/result") @ResponseStatus(HttpStatus.NO_CONTENT)
  void result(@RequestHeader(value = "X-Agent-Token", required = false) String token, @PathVariable UUID id, @Valid @RequestBody JobResult r) { agents.result(token, id, r); }
}
