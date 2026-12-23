package app.galla.compliance;
import app.galla.compliance.ComplianceDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
/** Food-safety record-keeping. Owners and managers set up the checks; the floor staff tick them and write down temperatures. */
@RestController @RequestMapping("/api/v1/compliance")
public class ComplianceController {
  private final ComplianceService svc;
  public ComplianceController(ComplianceService svc) { this.svc = svc; }
  @GetMapping("/today") @PreAuthorize("hasAnyRole('OWNER','MANAGER','CASHIER','CAPTAIN','KITCHEN')")
  Today today(@RequestParam UUID outletId) { return svc.today(CurrentUser.get().tenantId(), outletId); }
  @RequiresActiveSubscription @PostMapping("/tasks") @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
  ComplianceCreated addTask(@RequestParam UUID outletId, @Valid @RequestBody TaskIn in) { var c = CurrentUser.get(); return svc.addTask(c.tenantId(), c.userId(), outletId, in); }
  @RequiresActiveSubscription @DeleteMapping("/tasks/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
  void removeTask(@PathVariable UUID id) { var c = CurrentUser.get(); svc.removeTask(c.tenantId(), c.userId(), id); }
  @RequiresActiveSubscription @PostMapping("/tasks/{id}/log") @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAnyRole('OWNER','MANAGER','CASHIER','CAPTAIN','KITCHEN')")
  TaskView log(@PathVariable UUID id, @Valid @RequestBody LogIn in) { var c = CurrentUser.get(); return svc.log(c.tenantId(), c.userId(), id, in); }
  @RequiresActiveSubscription @PostMapping("/documents") @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
  ComplianceCreated addDocument(@RequestParam UUID outletId, @Valid @RequestBody DocIn in) { var c = CurrentUser.get(); return svc.addDocument(c.tenantId(), c.userId(), outletId, in); }
  @RequiresActiveSubscription @DeleteMapping("/documents/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
  void removeDocument(@PathVariable UUID id) { var c = CurrentUser.get(); svc.removeDocument(c.tenantId(), c.userId(), id); }
  @GetMapping("/report") @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
  ComplianceReport report(@RequestParam UUID outletId, @RequestParam LocalDate from, @RequestParam LocalDate to) { return svc.report(CurrentUser.get().tenantId(), outletId, from, to); }
}
