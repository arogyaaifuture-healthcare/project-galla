package app.galla.override;
import app.galla.override.OverrideService.Issued;
import app.galla.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/v1")
public class OverrideController {
  public record PinIn(@NotNull @Pattern(regexp = "^\\d{4,6}$", message = "PIN must be 4 to 6 digits") String pin) {}
  public record OverrideIn(@NotNull UUID outletId, @NotNull @Pattern(regexp = "^\\d{4,6}$", message = "PIN must be 4 to 6 digits") String pin) {}
  private final OverrideService svc;
  public OverrideController(OverrideService svc) { this.svc = svc; }

  @app.galla.subscription.RequiresActiveSubscription @PutMapping("/users/me/pin") @PreAuthorize("hasAnyRole('OWNER','MANAGER')") @ResponseStatus(HttpStatus.NO_CONTENT)
  void setPin(@Valid @RequestBody PinIn in) { var c = CurrentUser.get(); svc.setPin(c.tenantId(), c.userId(), in.pin()); }

  @app.galla.subscription.RequiresActiveSubscription @PostMapping("/auth/override")
  Issued override(@Valid @RequestBody OverrideIn in) { var c = CurrentUser.get(); return svc.issue(c.tenantId(), c.userId(), in.outletId(), in.pin()); }
}
