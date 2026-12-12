package app.galla.ordering;
import app.galla.ordering.OrderDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Thin adapter for orders and KOTs. Waiters/cashiers/managers/owners work orders; the kitchen role cannot. */
@RestController @RequestMapping("/api/v1/orders") @PreAuthorize("hasAnyRole('OWNER','MANAGER','CASHIER','CAPTAIN')")
public class OrderController {
  static final String OVERRIDE = "X-Override-Token";
  private final OrderService svc;
  public OrderController(OrderService svc) { this.svc = svc; }

  @GetMapping List<OrderSummary> list(@RequestParam UUID outletId, @RequestParam(required = false) String status) { return svc.list(CurrentUser.get().tenantId(), outletId, status); }
  @GetMapping("/{id}") OrderDetail get(@PathVariable UUID id) { return svc.get(CurrentUser.get().tenantId(), id); }
  @RequiresActiveSubscription @PostMapping @ResponseStatus(HttpStatus.CREATED)
  OrderDetail create(@Valid @RequestBody OrderIn in) { var c = CurrentUser.get(); return svc.create(c.tenantId(), c.userId(), in); }
  @RequiresActiveSubscription @PostMapping("/{id}/items") @ResponseStatus(HttpStatus.CREATED)
  OrderDetail addItem(@PathVariable UUID id, @Valid @RequestBody ItemIn in) { var c = CurrentUser.get(); return svc.addItem(c.tenantId(), c.userId(), id, in); }
  @RequiresActiveSubscription @PostMapping("/{id}/open-items") @ResponseStatus(HttpStatus.CREATED)
  OrderDetail addOpenItem(@PathVariable UUID id, @Valid @RequestBody OpenItemIn in) { var c = CurrentUser.get(); return svc.addOpenItem(c.tenantId(), c.userId(), c.role(), id, in); }
  @RequiresActiveSubscription @PostMapping("/{id}/items/{itemId}/save-as-menu-item") @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
  SavedMenuItem saveAsMenu(@PathVariable UUID id, @PathVariable UUID itemId, @Valid @RequestBody SaveAsMenuIn in) { var c = CurrentUser.get(); return svc.saveAsMenuItem(c.tenantId(), c.userId(), id, itemId, in.categoryId()); }
  @RequiresActiveSubscription @PatchMapping("/{id}/items/{itemId}")
  OrderDetail patchItem(@PathVariable UUID id, @PathVariable UUID itemId, @Valid @RequestBody ItemPatch p) { var c = CurrentUser.get(); return svc.updateItem(c.tenantId(), c.userId(), id, itemId, p); }
  @RequiresActiveSubscription @DeleteMapping("/{id}/items/{itemId}")
  OrderDetail removeDraft(@PathVariable UUID id, @PathVariable UUID itemId) { var c = CurrentUser.get(); return svc.removeDraft(c.tenantId(), c.userId(), id, itemId); }
  @RequiresActiveSubscription @PostMapping("/{id}/kots") @ResponseStatus(HttpStatus.CREATED)
  OrderDetail kots(@PathVariable UUID id) { var c = CurrentUser.get(); return svc.sendToKitchen(c.tenantId(), c.userId(), id); }
  @RequiresActiveSubscription @PostMapping("/{id}/items/{itemId}/cancel")
  OrderDetail cancelItem(@PathVariable UUID id, @PathVariable UUID itemId, @Valid @RequestBody ReasonIn in, @RequestHeader(value = OVERRIDE, required = false) String token) {
    var c = CurrentUser.get(); return svc.cancelItem(c.tenantId(), c.userId(), c.role(), id, itemId, in.reason(), token);
  }
  @RequiresActiveSubscription @PostMapping("/{id}/cancel")
  OrderDetail cancel(@PathVariable UUID id, @Valid @RequestBody ReasonIn in, @RequestHeader(value = OVERRIDE, required = false) String token) {
    var c = CurrentUser.get(); return svc.cancelOrder(c.tenantId(), c.userId(), c.role(), id, in.reason(), token);
  }
  @RequiresActiveSubscription @PostMapping("/{id}/transfer")
  OrderDetail transfer(@PathVariable UUID id, @Valid @RequestBody TransferIn in) { var c = CurrentUser.get(); return svc.transfer(c.tenantId(), c.userId(), id, in.tableId()); }
  @RequiresActiveSubscription @PostMapping("/{id}/merge")
  OrderDetail merge(@PathVariable UUID id, @Valid @RequestBody MergeIn in) { var c = CurrentUser.get(); return svc.merge(c.tenantId(), c.userId(), id, in.sourceOrderId()); }
}
