package app.galla.outlet;
import app.galla.outlet.OutletSettings.*;
import app.galla.security.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
/** The owner adds another outlet (the plan decides how many). */
@RestController @RequestMapping("/api/v1/outlets")
public class OutletAddController {
  private final OutletService outlets;
  public OutletAddController(OutletService outlets) { this.outlets = outlets; }
  @app.galla.subscription.RequiresActiveSubscription @PostMapping @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasRole('OWNER')")
  View add(@Valid @RequestBody NewOutlet in) { var c = CurrentUser.get(); return outlets.create(c.tenantId(), c.userId(), in); }
}
