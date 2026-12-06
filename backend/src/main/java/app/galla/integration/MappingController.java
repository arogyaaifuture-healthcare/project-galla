package app.galla.integration;
import app.galla.integration.MappingDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** S37 "Mapping needed": owner and manager (plan permission table). */
@RestController @RequestMapping("/api/v1/integrations/mappings")
public class MappingController {
  private final MappingService svc;
  public MappingController(MappingService svc) { this.svc = svc; }

  @GetMapping @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
  List<MappingView> mappings(@RequestParam UUID accountId) { return svc.mappings(CurrentUser.get().tenantId(), accountId); }
  @GetMapping("/needed") @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
  List<NeededView> needed(@RequestParam UUID accountId) { return svc.needed(CurrentUser.get().tenantId(), accountId); }
  @RequiresActiveSubscription @PutMapping @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
  MappingView save(@Valid @RequestBody MappingIn in) { var c = CurrentUser.get(); return svc.save(c.tenantId(), c.userId(), in); }
  @RequiresActiveSubscription @DeleteMapping("/{id}") @PreAuthorize("hasAnyRole('OWNER','MANAGER')") @ResponseStatus(HttpStatus.NO_CONTENT)
  void delete(@PathVariable UUID id) { var c = CurrentUser.get(); svc.delete(c.tenantId(), c.userId(), id); }
}
