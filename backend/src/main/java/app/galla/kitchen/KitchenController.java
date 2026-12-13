package app.galla.kitchen;
import app.galla.kitchen.KitchenDtos.Board;
import app.galla.security.CurrentUser;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Read-only kitchen board for the people who cook and serve. Nothing here changes data. */
@RestController @RequestMapping("/api/v1/kitchen") @PreAuthorize("hasAnyRole('OWNER','MANAGER','CASHIER','CAPTAIN','KITCHEN')")
public class KitchenController {
  private final KitchenService kitchen; private final KitchenWatch watch;
  public KitchenController(KitchenService kitchen, KitchenWatch watch) { this.kitchen = kitchen; this.watch = watch; }
  @GetMapping("/board") Board board(@RequestParam UUID outletId) { return kitchen.board(CurrentUser.get().tenantId(), outletId); }

  /** Live board: answers when the board differs from {@code since} (a value from an earlier answer), or after about 20 seconds with changed=false. */
  @GetMapping("/board/live") LiveBoard live(@RequestParam UUID outletId, @RequestParam(required = false) String since) throws InterruptedException {
    var c = watch.await(CurrentUser.get().tenantId(), outletId, since == null || since.length() > 20 ? null : since, 20_000);
    if (c == null) throw new app.galla.common.ApiException(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_LIVE_SCREENS", "Too many live screens. Refreshing normally.");
    return new LiveBoard(c.hash(), c.board() != null, c.board());
  }
  public record LiveBoard(String hash, boolean changed, Board board) {}
}
