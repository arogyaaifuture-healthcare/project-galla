package app.galla.offline;
import app.galla.offline.BillingPackDtos.BillingPack;
import app.galla.security.CurrentUser;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** The billing settings and item taxes a counter saves so it can bill with no internet. */
@RestController @RequestMapping("/api/v1")
public class BillingPackController {
  private final BillingPackService packs;
  public BillingPackController(BillingPackService packs) { this.packs = packs; }
  @PreAuthorize("hasAnyRole('OWNER','MANAGER','CASHIER')") @GetMapping("/sync/billing-pack")
  BillingPack pack(@RequestParam UUID outletId) { return packs.pack(CurrentUser.get().tenantId(), outletId); }
}
