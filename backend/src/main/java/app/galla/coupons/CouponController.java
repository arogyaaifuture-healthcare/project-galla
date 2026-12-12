package app.galla.coupons;

import app.galla.coupons.CouponDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Thin adapter. Coupons are set up by the owner or a manager; cashiers only type a code on the bill. */
@RestController @RequestMapping("/api/v1/coupons") @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
public class CouponController {
  private final CouponService coupons;
  CouponController(CouponService coupons) { this.coupons = coupons; }

  @GetMapping List<CouponView> list(@RequestParam(required = false) UUID outletId) { return coupons.list(CurrentUser.get().tenantId(), outletId); }
  @GetMapping("/{id}") CouponView get(@PathVariable UUID id) { return coupons.get(CurrentUser.get().tenantId(), id); }
  @RequiresActiveSubscription @PostMapping @ResponseStatus(HttpStatus.CREATED)
  CouponView create(@Valid @RequestBody CouponIn in) { var c = CurrentUser.get(); return coupons.create(c.tenantId(), c.userId(), in); }
  @RequiresActiveSubscription @PutMapping("/{id}")
  CouponView update(@PathVariable UUID id, @Valid @RequestBody CouponIn in) { var c = CurrentUser.get(); return coupons.update(c.tenantId(), c.userId(), id, in); }
  @RequiresActiveSubscription @PostMapping("/{id}/active")
  CouponView active(@PathVariable UUID id, @Valid @RequestBody ActiveIn in) { var c = CurrentUser.get(); return coupons.setActive(c.tenantId(), c.userId(), id, in.active()); }
}
