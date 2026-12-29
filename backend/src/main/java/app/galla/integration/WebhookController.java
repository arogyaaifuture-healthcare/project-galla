package app.galla.integration;
import app.galla.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Where a delivery platform sends its orders. Public (no login): the platform cannot sign in, so the body is verified by signature instead.
 * The raw body is read as-is (the signature is over those exact bytes) and limited to 256 KB.
 */
@RestController @RequestMapping("/api/v1/webhooks/orders")
public class WebhookController {
  static final int MAX_BYTES = 256 * 1024;
  private final WebhookService svc; private final WebhookRateLimit limit;
  public WebhookController(WebhookService svc, WebhookRateLimit limit) { this.svc = svc; this.limit = limit; }

  /** Allowed whatever the subscription says: the caller is a platform, not a signed-in user, and an order that arrives must not be lost. Accepting it still needs an active subscription. */
  @app.galla.subscription.AllowedWhenInactive @PostMapping("/{provider}/{accountId}")
  Map<String, String> receive(@PathVariable String provider, @PathVariable UUID accountId, HttpServletRequest req) throws IOException {
    limit.check(accountId.toString());
    if (req.getContentLengthLong() > MAX_BYTES) throw tooLarge();
    var bytes = req.getInputStream().readNBytes(MAX_BYTES + 1);
    if (bytes.length > MAX_BYTES) throw tooLarge();
    var headers = new HashMap<String, String>();
    for (var n : Collections.list(req.getHeaderNames())) headers.put(n.toLowerCase(), req.getHeader(n));
    return Map.of("result", svc.handle(provider, accountId, new String(bytes, StandardCharsets.UTF_8), headers));
  }
  private static ApiException tooLarge() { return new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "PAYLOAD_TOO_LARGE", "The request body is too large"); }
}
