package app.galla.integration;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Settlement figures and the orders-versus-payouts report (plan 27.A.8). Galla records what it is told and subtracts nothing on its own. */
public final class ReconDtos {
  private ReconDtos() {}
  /** What the platform reported or the owner typed for one order. Each is optional, at least one is needed; nothing is calculated from the others. */
  public record SettlementIn(@Pattern(regexp = "^\\d{1,3}(\\.\\d{1,2})?$") String commissionPercent, @Pattern(regexp = "^\\d{1,10}(\\.\\d{1,2})?$") String commissionAmount, @Pattern(regexp = "^\\d{1,10}(\\.\\d{1,2})?$") String settlementAmount) {}
  public record PayoutIn(@NotNull UUID accountId, @NotNull LocalDate periodFrom, @NotNull LocalDate periodTo, @NotBlank @Pattern(regexp = "^\\d{1,10}(\\.\\d{1,2})?$") String amountReceived, @Size(max = 200) String reference, @Size(max = 500) String notes) {}
  public record PayoutView(UUID id, UUID accountId, LocalDate periodFrom, LocalDate periodTo, String amountReceived, String reference, String notes, Instant enteredAt) {}
  public record SettlementView(UUID id, String commissionPercent, String commissionAmount, String settlementAmount) {}

  /** One online order in the period. {@code id} lets the screen enter its settlement. */
  public record Row(UUID id, String externalOrderId, LocalDate businessDate, String status, String platformTotal, String gallaBillTotal, String commissionPercent, String commissionAmount, String settlementAmount) {}
  /** An order entered by hand for this platform: it has no inbox row. */
  public record ManualRow(String externalRef, LocalDate businessDate, String gallaBillTotal) {}
  public record Report(UUID accountId, String accountName, LocalDate from, LocalDate to,
      String expected, String received, String difference, int handedOver, int handedOverWithoutSettlement, int payoutCount, List<Row> orders, List<ManualRow> manualOrders, String manualTotal) {}
}
