package app.galla.integration;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * A pretend platform ("provx") for tests and for trying the whole flow without a real platform. Off unless {@code galla.integration.fake-platform=true}
 * (environment variable GALLA_INTEGRATION_FAKE_PLATFORM), so it can never answer on a production server by accident.
 * Webhook: JSON body, header {@code x-provx-signature} = lower-case hex HMAC-SHA256 of the raw body with the account's webhook secret.
 * Outbound: records the call. Access details containing "fail-temporary" fail in a retryable way, "fail-permanent" for good.
 */
@Component
@ConditionalOnProperty(name = "galla.integration.fake-platform", havingValue = "true")
public class FakePlatformAdapter implements PlatformAdapter {
  public static final String CODE = "provx";
  public static final String SIGNATURE_HEADER = "x-provx-signature";
  private final ObjectMapper om; private final List<OutboundCall> calls = new CopyOnWriteArrayList<>();
  FakePlatformAdapter(ObjectMapper om) { this.om = om; }

  @Override public String provider() { return CODE; }
  /** What the fake has been sent so far (for tests). */
  public List<OutboundCall> calls() { return new ArrayList<>(calls); }
  public void clear() { calls.clear(); }
  public static String sign(String body, String secret) {
    try {
      var mac = Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      return HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
    } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
  }

  @Override public WebhookEvent parse(String rawBody, Map<String, String> headers, String secret) {
    var given = headers.get(SIGNATURE_HEADER);
    if (given == null || !MessageDigest.isEqual(sign(rawBody, secret).getBytes(StandardCharsets.UTF_8), given.trim().toLowerCase().getBytes(StandardCharsets.UTF_8))) throw new WebhookRejectedException(true, "Signature does not match");
    try {
      JsonNode n = om.readTree(rawBody);
      var type = text(n, "type");
      if ("order.created".equals(type)) {
        var o = n.path("order"); var lines = new ArrayList<InboundOrder.Line>();
        for (var i : o.path("items")) lines.add(new InboundOrder.Line(text(i, "id"), blankToNull(text(i, "variantId")), text(i, "name"), new BigDecimal(i.path("qty").asText("0")), new BigDecimal(i.path("price").asText("-1"))));
        var placed = o.hasNonNull("placedAt") ? Instant.parse(o.get("placedAt").asText()) : null;
        return WebhookEvent.newOrder(new InboundOrder(text(o, "id"), placed, lines, o.path("paymentMode").asText("UNKNOWN"), o.hasNonNull("total") ? new BigDecimal(o.get("total").asText()) : null, blankToNull(text(o, "note")), rawBody));
      }
      var id = text(n, "orderId"); var eventId = text(n, "eventId");
      return switch (type == null ? "" : type) {
        case "order.cancelled" -> WebhookEvent.status(id, ExternalStatus.CANCELLED, eventId, text(n, "reason"));
        case "order.ready" -> WebhookEvent.status(id, ExternalStatus.READY, eventId, null);
        case "order.picked_up" -> WebhookEvent.status(id, ExternalStatus.HANDED_OVER, eventId, null);
        default -> throw new WebhookRejectedException(false, "Unknown event type");
      };
    } catch (WebhookRejectedException e) { throw e;
    } catch (Exception e) { throw new WebhookRejectedException(false, "The body is not a valid provx event"); }
  }
  private static String text(JsonNode n, String f) { return n.hasNonNull(f) ? n.get(f).asText() : null; }
  private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s; }

  @Override public void send(OutboundCall call, String credentials) {
    if (credentials.contains("fail-permanent")) throw new PlatformException("provx refused the request", false);
    if (credentials.contains("fail-temporary")) throw new PlatformException("provx is not answering", true);
    calls.add(call);
  }
}
