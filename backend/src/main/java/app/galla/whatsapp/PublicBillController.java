package app.galla.whatsapp;

import app.galla.subscription.AllowedWhenInactive;
import app.galla.whatsapp.WhatsappDtos.PublicBill;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** The page a customer opens from the bill link. No sign-in; the long random link is the key. */
@RestController @RequestMapping("/api/v1/public")
public class PublicBillController {
  private final ShareService shares; private final PublicBillRateLimit limit;
  PublicBillController(ShareService shares, PublicBillRateLimit limit) { this.shares = shares; this.limit = limit; }

  @AllowedWhenInactive @GetMapping("/bills/{token}")
  ResponseEntity<PublicBill> bill(@PathVariable String token, HttpServletRequest req) {
    String caller = req.getHeader("CF-Connecting-IP");
    if (caller == null || caller.isBlank()) { String f = req.getHeader("X-Forwarded-For"); caller = f != null && !f.isBlank() ? f.split(",")[0].trim() : req.getRemoteAddr(); }
    limit.check(caller);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Robots-Tag", "noindex, nofollow").header("Referrer-Policy", "no-referrer").body(shares.publicBill(token));
  }
}
