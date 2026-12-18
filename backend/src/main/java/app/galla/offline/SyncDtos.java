package app.galla.offline;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** What a counter sends when the internet is back, and what the server answers. One command carries a whole order and everything done on it. */
public final class SyncDtos {
  private SyncDtos() {}
  public static final String ORDER_SYNC = "ORDER_SYNC";

  public record CommandIn(@NotNull UUID commandId, @Min(1) long deviceSeq, @NotBlank @Size(max = 40) String type, @Min(1) int schemaVersion, @NotNull UUID aggregateId, UUID dependsOn, @NotNull Instant clientCreatedAt, @NotNull JsonNode payload) {}
  public record PushIn(@NotNull @Valid List<CommandIn> commands) {}
  /** result is APPLIED, CONFLICT_FLAGGED, DUPLICATE or REJECTED. serverOrderNo is the number the server gave the order. */
  public record CommandResult(UUID commandId, String result, String error, Integer serverOrderNo, List<String> conflicts) {}
  public record PushOut(List<CommandResult> results, Instant serverTime) {}

  // ---- the order document (payload of ORDER_SYNC, schemaVersion 1). Orders, lines, kitchen tickets, bills and payments only ever get added, so merging by id is safe to repeat.
  public record OrderDoc(@NotNull UUID id, @Min(1) int deviceOrderNo, @NotBlank String orderType, UUID tableId, String notes, @NotNull LocalDate businessDate, @NotNull Instant createdAt,
      List<ItemDoc> items, List<KotDoc> kots, List<BillDoc> bills) {}
  public record ModifierDoc(UUID id, String name, BigDecimal price) {}
  public record ItemDoc(UUID id, UUID menuItemId, UUID variantId, String name, BigDecimal quantity, BigDecimal unitPrice, BigDecimal listUnitPrice, String notes, UUID kotId, UUID stationId, UUID taxProfileId,
      List<ModifierDoc> modifiers, Instant createdAt) {}
  public record KotDoc(UUID id, int deviceKotNo, UUID stationId, Instant sentAt) {}
  public record TaxDoc(String name, BigDecimal ratePercent, BigDecimal amount) {}
  public record LineDoc(int lineNo, String type, UUID orderItemId, String name, BigDecimal quantity, BigDecimal unitPrice, BigDecimal gross, BigDecimal discount, BigDecimal taxable, BigDecimal tax, BigDecimal total, List<TaxDoc> taxes) {}
  public record PaymentDoc(UUID id, String method, BigDecimal amount, BigDecimal tendered, BigDecimal change, String reference, Instant createdAt, UUID paymentAccountId, BigDecimal tip) {}
  public record BillDoc(UUID id, String series, String fiscalYear, int seq, String billNumber, boolean pricesIncludeTax, BigDecimal subtotal, String discountType, BigDecimal discountValue, BigDecimal discountTotal, String discountReason,
      BigDecimal serviceChargeTotal, BigDecimal taxTotal, BigDecimal totalBeforeRoundOff, BigDecimal roundOff, BigDecimal grandTotal, String customerName, String customerPhone, UUID userId, Instant generatedAt,
      List<LineDoc> lines, List<PaymentDoc> payments) {}

  // ---- for the owner's screens
  public record ConflictView(UUID id, UUID deviceId, String deviceName, UUID orderId, UUID billId, String billNumber, String type, String severity, String details, String status, String resolutionNote, Instant createdAt, Instant resolvedAt) {}
  public record ResolveIn(@NotBlank @Size(min = 5, max = 300) String note) {}
  public record CommandView(UUID id, UUID commandId, UUID deviceId, String deviceName, String type, String status, String errorCode, int attempts, Instant clientCreatedAt, Instant receivedAt, String payload) {}
  public record GapView(UUID id, UUID deviceId, String deviceName, String series, String fiscalYear, int fromSeq, int toSeq, String cause, String status, String explanation, Instant detectedAt, Instant explainedAt) {}
  public record ExplainIn(@NotBlank @Size(min = 5, max = 300) String explanation) {}
  /** The unsent orders file of a terminal that was switched off, as saved by "Download unsent orders". */
  public record FinalIn(@NotNull @Size(min = 1, max = 50) List<JsonNode> orders) {}
}
