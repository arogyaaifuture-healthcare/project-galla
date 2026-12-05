package app.galla.printing;
import app.galla.printing.AgentDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Owner and manager screens for print agents and the print queue. */
@RestController @RequestMapping("/api/v1")
public class PrintAgentController {
  private final PrintAgentService agents;
  public PrintAgentController(PrintAgentService agents) { this.agents = agents; }

  @PreAuthorize("hasAnyRole('OWNER','MANAGER')") @GetMapping("/print-agents")
  List<AgentView> list(@RequestParam UUID outletId) { return agents.list(CurrentUser.get().tenantId(), outletId); }
  @RequiresActiveSubscription @PreAuthorize("hasAnyRole('OWNER','MANAGER')") @PostMapping("/print-agents") @ResponseStatus(HttpStatus.CREATED)
  AgentCreated create(@Valid @RequestBody AgentIn in) { var c = CurrentUser.get(); return agents.create(c.tenantId(), c.userId(), in); }
  @RequiresActiveSubscription @PreAuthorize("hasAnyRole('OWNER','MANAGER')") @PatchMapping("/print-agents/{id}")
  AgentView patch(@PathVariable UUID id, @RequestBody AgentPatch p) { var c = CurrentUser.get(); return agents.setActive(c.tenantId(), c.userId(), id, !Boolean.FALSE.equals(p.active())); }
  @PreAuthorize("hasAnyRole('OWNER','MANAGER')") @GetMapping("/print-jobs")
  List<JobView> jobs(@RequestParam UUID outletId) { return agents.jobs(CurrentUser.get().tenantId(), outletId); }
  @RequiresActiveSubscription @PreAuthorize("hasAnyRole('OWNER','MANAGER')") @PostMapping("/print-jobs/{id}/retry") @ResponseStatus(HttpStatus.NO_CONTENT)
  void retry(@PathVariable UUID id) { var c = CurrentUser.get(); agents.retry(c.tenantId(), c.userId(), id); }
}
