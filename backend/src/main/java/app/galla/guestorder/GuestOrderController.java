package app.galla.guestorder;

import app.galla.guestorder.GuestOrderDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.AllowedWhenInactive;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** The guest's page (no sign-in; the long table code is the key) and the staff side that accepts the orders. */
@RestController @RequestMapping("/api/v1")
class GuestOrderController {
  private static final String STAFF = "hasAnyRole('OWNER','MANAGER','CASHIER','CAPTAIN')", ADMIN = "hasAnyRole('OWNER','MANAGER')";
  private final GuestOrderService svc;
  GuestOrderController(GuestOrderService svc) { this.svc = svc; }

  static String caller(HttpServletRequest req) {
    String c = req.getHeader("CF-Connecting-IP");
    if (c == null || c.isBlank()) { String f = req.getHeader("X-Forwarded-For"); c = f != null && !f.isBlank() ? f.split(",")[0].trim() : req.getRemoteAddr(); }
    return c;
  }
  private static <T> ResponseEntity<T> noStore(HttpStatus s, T body) { return ResponseEntity.status(s).cacheControl(CacheControl.noStore()).header("X-Robots-Tag", "noindex, nofollow").header("Referrer-Policy", "no-referrer").body(body); }

  @AllowedWhenInactive @GetMapping("/public/table/{token}") ResponseEntity<PublicMenu> menu(@PathVariable String token, HttpServletRequest req) { return noStore(HttpStatus.OK, svc.menu(token, caller(req))); }
  @AllowedWhenInactive @PostMapping("/public/table/{token}/orders") ResponseEntity<GuestOrderView> submit(@PathVariable String token, @Valid @RequestBody GuestIn in, HttpServletRequest req) { return noStore(HttpStatus.CREATED, svc.submit(token, in, caller(req))); }
  @AllowedWhenInactive @GetMapping("/public/table/{token}/orders/{id}") ResponseEntity<GuestOrderView> status(@PathVariable String token, @PathVariable UUID id, HttpServletRequest req) { return noStore(HttpStatus.OK, svc.status(token, id, caller(req))); }

  @PreAuthorize(STAFF) @GetMapping("/guest-orders") List<PendingView> pending(@RequestParam UUID outletId) { return svc.pending(CurrentUser.get().tenantId(), outletId); }
  @RequiresActiveSubscription @PreAuthorize(STAFF) @PostMapping("/guest-orders/{id}/accept")
  GuestOrderView accept(@PathVariable UUID id) { var c = CurrentUser.get(); return svc.accept(c.tenantId(), c.userId(), id); }
  @RequiresActiveSubscription @PreAuthorize(STAFF) @PostMapping("/guest-orders/{id}/reject")
  void reject(@PathVariable UUID id, @Valid @RequestBody RejectIn in) { var c = CurrentUser.get(); svc.reject(c.tenantId(), c.userId(), id, in.reason()); }

  @PreAuthorize(ADMIN) @GetMapping("/outlets/{outletId}/qr-ordering") ModeView mode(@PathVariable UUID outletId) { return svc.mode(CurrentUser.get().tenantId(), outletId); }
  @RequiresActiveSubscription @PreAuthorize(ADMIN) @PutMapping("/outlets/{outletId}/qr-ordering")
  ModeView setMode(@PathVariable UUID outletId, @Valid @RequestBody ModeIn in) { var c = CurrentUser.get(); return svc.setMode(c.tenantId(), c.userId(), outletId, in.mode()); }
  @PreAuthorize(ADMIN) @GetMapping("/outlets/{outletId}/table-qr") List<TableQr> tables(@PathVariable UUID outletId) { return svc.tables(CurrentUser.get().tenantId(), outletId); }
  @RequiresActiveSubscription @PreAuthorize(ADMIN) @PostMapping("/tables/{tableId}/qr")
  TableQr newCode(@PathVariable UUID tableId) { var c = CurrentUser.get(); return svc.newCode(c.tenantId(), c.userId(), tableId); }
}
