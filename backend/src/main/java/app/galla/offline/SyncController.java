package app.galla.offline;
import app.galla.offline.SyncDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.AllowedWhenInactive;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Counters send what they did while offline; owner and manager look at what needs a person's eyes. */
@RestController @RequestMapping("/api/v1/sync")
public class SyncController {
  private final SyncService sync;
  public SyncController(SyncService sync) { this.sync = sync; }

  /**
   * Allowed even when the subscription has lapsed: a sale that already happened must never be lost because of billing status.
   * The terminal's own key and user token are both needed.
   */
  @AllowedWhenInactive @PreAuthorize("hasAnyRole('OWNER','MANAGER','CASHIER','CAPTAIN')") @PostMapping("/push")
  PushOut push(@RequestHeader(value = "X-Device-Key", required = false) String key, @Valid @RequestBody PushIn in) { var c = CurrentUser.get(); return sync.push(c.tenantId(), c.userId(), key, in); }

  @PreAuthorize("hasAnyRole('OWNER','MANAGER')") @GetMapping("/conflicts")
  List<ConflictView> conflicts(@RequestParam UUID outletId, @RequestParam(required = false) String status) { return sync.conflicts(CurrentUser.get().tenantId(), outletId, status); }
  @RequiresActiveSubscription @PreAuthorize("hasAnyRole('OWNER','MANAGER')") @PostMapping("/conflicts/{id}/resolve") @ResponseStatus(HttpStatus.NO_CONTENT)
  void resolve(@PathVariable UUID id, @Valid @RequestBody ResolveIn in) { var c = CurrentUser.get(); sync.resolveConflict(c.tenantId(), c.userId(), id, in.note()); }

  @PreAuthorize("hasRole('OWNER')") @GetMapping("/commands")
  List<CommandView> commands(@RequestParam UUID outletId, @RequestParam(required = false) String status) { return sync.commands(CurrentUser.get().tenantId(), outletId, status); }
  @RequiresActiveSubscription @PreAuthorize("hasRole('OWNER')") @PostMapping("/commands/{id}/retry")
  CommandResult retry(@PathVariable UUID id) { var c = CurrentUser.get(); return sync.retry(c.tenantId(), c.userId(), id); }
}
