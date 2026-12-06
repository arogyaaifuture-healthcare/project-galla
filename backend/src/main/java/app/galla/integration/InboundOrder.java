package app.galla.integration;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Galla's normalised view of an order from any platform. An adapter fills this in; nothing here is platform specific. {@code raw} keeps the original body for support. */
public record InboundOrder(String externalOrderId, Instant placedAt, List<Line> lines, String paymentMode, BigDecimal providerTotal, String note, String raw) {
  public record Line(String externalItemId, String externalVariantId, String name, BigDecimal quantity, BigDecimal unitPrice) {
    /** The mapping key: a line without a variant uses the empty string, so "no variant" and "a variant" never collide. */
    public String variantKey() { return externalVariantId == null ? "" : externalVariantId; }
  }
  public static final int MAX_LINES = 200;

  /** Null when the order is usable, otherwise a short reason. */
  public String problem() {
    if (externalOrderId == null || externalOrderId.isBlank() || externalOrderId.length() > 120) return "externalOrderId is required (up to 120 characters)";
    if (lines == null || lines.size() > MAX_LINES) return "lines are required (at most " + MAX_LINES + ")";
    if (paymentMode != null && !List.of("PREPAID", "COD", "UNKNOWN").contains(paymentMode)) return "paymentMode must be PREPAID, COD or UNKNOWN";
    if (providerTotal != null && providerTotal.signum() < 0) return "providerTotal cannot be negative";
    for (var l : lines) {
      if (l == null || l.externalItemId() == null || l.externalItemId().isBlank() || l.name() == null || l.name().isBlank()) return "every line needs an item id and a name";
      if (l.quantity() == null || l.quantity().signum() <= 0) return "every line needs a positive quantity";
      if (l.unitPrice() == null || l.unitPrice().signum() < 0) return "every line needs a price of zero or more";
    }
    return null;
  }
}
