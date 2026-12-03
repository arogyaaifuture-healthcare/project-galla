package app.galla.reporting;
import app.galla.reporting.DayCloseDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Closing the trading day. Reading the status is open to cashiers too; closing is for the owner and the manager, reopening for the owner. */
@RestController @RequestMapping("/api/v1/day-closing")
public class DayCloseController {
  private final DayCloseService days;
  public DayCloseController(DayCloseService days) { this.days = days; }

  @GetMapping("/current") @PreAuthorize("hasAnyRole('OWNER','MANAGER','CASHIER')")
  Current current(@RequestParam UUID outletId, @RequestParam(required = false) String date) { return days.current(CurrentUser.get().tenantId(), outletId, date); }
  @GetMapping("/recent") @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
  List<Closing> recent(@RequestParam UUID outletId) { return days.recent(CurrentUser.get().tenantId(), outletId); }
  @GetMapping("/{id}") @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
  Closing get(@PathVariable UUID id) { return days.get(CurrentUser.get().tenantId(), id); }
  @RequiresActiveSubscription @PostMapping("/close") @PreAuthorize("hasAnyRole('OWNER','MANAGER')") @ResponseStatus(HttpStatus.CREATED)
  Closing close(@Valid @RequestBody CloseIn in) { var c = CurrentUser.get(); return days.close(c.tenantId(), c.userId(), c.role(), in); }
  @RequiresActiveSubscription @PostMapping("/{id}/resend-email") @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
  Closing resend(@PathVariable UUID id) { var c = CurrentUser.get(); return days.resendEmail(c.tenantId(), c.userId(), id); }
  @RequiresActiveSubscription @PostMapping("/{id}/reopen") @PreAuthorize("hasRole('OWNER')")
  Closing reopen(@PathVariable UUID id, @Valid @RequestBody ReopenIn in) { var c = CurrentUser.get(); return days.reopen(c.tenantId(), c.userId(), id, in.reason()); }
}
