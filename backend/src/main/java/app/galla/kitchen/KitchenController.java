package app.galla.kitchen;
import app.galla.kitchen.KitchenDtos.Board;
import app.galla.security.CurrentUser;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Read-only kitchen board for the people who cook and serve. Nothing here changes data. */
@RestController @RequestMapping("/api/v1/kitchen") @PreAuthorize("hasAnyRole('OWNER','MANAGER','CASHIER','CAPTAIN','KITCHEN')")
public class KitchenController {
  private final KitchenService kitchen;
  public KitchenController(KitchenService kitchen) { this.kitchen = kitchen; }
  @GetMapping("/board") Board board(@RequestParam UUID outletId) { return kitchen.board(CurrentUser.get().tenantId(), outletId); }
}
