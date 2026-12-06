package app.galla.integration;
import app.galla.integration.InboxDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Online-order inbox (S36). Owners, managers, cashiers and the kitchen can look; owners, managers and cashiers can reject. Accepting needs the same three roles. */
@RestController @RequestMapping("/api/v1/integrations/orders")
public class OrderInboxController {
  private final OrderInboxService svc;
  public OrderInboxController(OrderInboxService svc) { this.svc = svc; }

  @GetMapping @PreAuthorize("hasAnyRole('OWNER','MANAGER','CASHIER','KITCHEN')")
  List<OrderView> orders(@RequestParam(required = false) UUID outletId, @RequestParam(required = false) String status) { return svc.orders(CurrentUser.get().tenantId(), outletId, status); }
  @GetMapping("/{id}") @PreAuthorize("hasAnyRole('OWNER','MANAGER','CASHIER','KITCHEN')")
  InboxDetail detail(@PathVariable UUID id) { return svc.detail(CurrentUser.get().tenantId(), id); }
  @RequiresActiveSubscription @PostMapping("/{id}/accept") @PreAuthorize("hasAnyRole('OWNER','MANAGER','CASHIER')")
  OrderView accept(@PathVariable UUID id) { var c = CurrentUser.get(); return svc.accept(c.tenantId(), c.userId(), id); }
  @RequiresActiveSubscription @PostMapping("/{id}/status") @PreAuthorize("hasAnyRole('OWNER','MANAGER','CASHIER','KITCHEN')")
  OrderView status(@PathVariable UUID id, @Valid @RequestBody StatusIn in) { var c = CurrentUser.get(); return svc.progress(c.tenantId(), c.userId(), id, ExternalStatus.valueOf(in.status())); }
  @RequiresActiveSubscription @PostMapping("/{id}/reject") @PreAuthorize("hasAnyRole('OWNER','MANAGER','CASHIER')")
  OrderView reject(@PathVariable UUID id, @Valid @RequestBody RejectIn in) { var c = CurrentUser.get(); return svc.reject(c.tenantId(), c.userId(), id, in.reason()); }
}
