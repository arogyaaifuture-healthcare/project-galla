package app.galla.insights;
import app.galla.insights.MenuReaderDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
/** Photo to menu: the owner sends a picture of a printed menu and gets a draft to review. Nothing is saved here. */
@RestController @RequestMapping("/api/v1/menu/photo-import") @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
class MenuReaderController {
  private final MenuReaderService svc;
  MenuReaderController(MenuReaderService svc) { this.svc = svc; }
  @GetMapping("/status") Map<String, Boolean> status() { return Map.of("available", svc.available()); }
  @RequiresActiveSubscription @PostMapping MenuDraft read(@Valid @RequestBody MenuReadIn in) { var c = CurrentUser.get(); return svc.read(c.tenantId(), c.userId(), in); }
}
