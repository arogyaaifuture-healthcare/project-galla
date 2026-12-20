package app.galla.ownsite;

import app.galla.ownsite.OwnSiteDtos.*;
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

/** The restaurant's own ordering link: the guest's page (no sign-in), the staff list that accepts orders, and the owner's settings. */
@RestController @RequestMapping("/api/v1")
class OwnSiteController {
  private static final String STAFF = "hasAnyRole('OWNER','MANAGER','CASHIER')", ADMIN = "hasAnyRole('OWNER','MANAGER')";
  private final OwnSiteService svc;
  OwnSiteController(OwnSiteService svc) { this.svc = svc; }

  private static String caller(HttpServletRequest req) {
    String c = req.getHeader("CF-Connecting-IP");
    if (c == null || c.isBlank()) { String f = req.getHeader("X-Forwarded-For"); c = f != null && !f.isBlank() ? f.split(",")[0].trim() : req.getRemoteAddr(); }
    return c;
  }
  private static <T> ResponseEntity<T> noStore(HttpStatus s, T body) { return ResponseEntity.status(s).cacheControl(CacheControl.noStore()).header("X-Robots-Tag", "noindex").body(body); }

  @AllowedWhenInactive @GetMapping("/public/order/{slug}") ResponseEntity<OwnPublicPage> page(@PathVariable String slug, HttpServletRequest req) { return noStore(HttpStatus.OK, svc.page(slug, caller(req))); }
  @AllowedWhenInactive @PostMapping("/public/order/{slug}/orders") ResponseEntity<OwnOrderView> submit(@PathVariable String slug, @Valid @RequestBody OwnOrderIn in, HttpServletRequest req) { return noStore(HttpStatus.CREATED, svc.submit(slug, in, caller(req))); }
  @AllowedWhenInactive @GetMapping("/public/order/{slug}/orders/{id}") ResponseEntity<OwnOrderView> status(@PathVariable String slug, @PathVariable UUID id, HttpServletRequest req) { return noStore(HttpStatus.OK, svc.status(slug, id, caller(req))); }

  @PreAuthorize(STAFF) @GetMapping("/own-orders") List<OwnPending> pending(@RequestParam UUID outletId) { return svc.pending(CurrentUser.get().tenantId(), outletId); }
  @RequiresActiveSubscription @PreAuthorize(STAFF) @PostMapping("/own-orders/{id}/accept") OwnOrderView accept(@PathVariable UUID id) { var c = CurrentUser.get(); return svc.accept(c.tenantId(), c.userId(), id); }
  @RequiresActiveSubscription @PreAuthorize(STAFF) @PostMapping("/own-orders/{id}/reject") void reject(@PathVariable UUID id, @Valid @RequestBody OwnRejectIn in) { var c = CurrentUser.get(); svc.reject(c.tenantId(), c.userId(), id, in.reason()); }

  @PreAuthorize(ADMIN) @GetMapping("/outlets/{outletId}/ordering-page") OwnPageView settings(@PathVariable UUID outletId) { return svc.settings(CurrentUser.get().tenantId(), outletId); }
  @RequiresActiveSubscription @PreAuthorize(ADMIN) @PutMapping("/outlets/{outletId}/ordering-page") OwnPageView save(@PathVariable UUID outletId, @Valid @RequestBody OwnPageIn in) { var c = CurrentUser.get(); return svc.saveSettings(c.tenantId(), c.userId(), outletId, in); }
}
