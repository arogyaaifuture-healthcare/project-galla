package app.galla.insights;
import app.galla.insights.StockReaderDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
/** Photo to stock: the owner sends a picture of a stock list or purchase bill and gets a draft to review. Nothing is saved here. */
@RestController @RequestMapping("/api/v1/inventory/photo-import") @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
class StockReaderController {
  private final StockReaderService svc;
  StockReaderController(StockReaderService svc) { this.svc = svc; }
  @GetMapping("/status") Map<String, Boolean> status() { return Map.of("available", svc.available()); }
  @RequiresActiveSubscription @PostMapping StockDraft read(@Valid @RequestBody StockReadIn in) { var c = CurrentUser.get(); return svc.read(c.tenantId(), c.userId(), in); }
}
