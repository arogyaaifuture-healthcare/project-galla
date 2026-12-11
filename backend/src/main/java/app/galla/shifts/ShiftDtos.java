package app.galla.shifts;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class ShiftDtos {
  private ShiftDtos() {}
  static final String MONEY = "^\\d{1,10}(\\.\\d{1,2})?$";
  public record OpenIn(@NotNull UUID outletId, @NotBlank @Pattern(regexp = MONEY, message = "Opening cash must be an amount with at most 2 decimals") String openingFloat, UUID deviceId) {}
  public record MovementIn(@NotNull @Pattern(regexp = "PAY_IN|PAY_OUT|DROP") String kind, @NotBlank @Pattern(regexp = MONEY, message = "Amount must have at most 2 decimals") String amount,
      @NotBlank @Size(max = 30) String reasonCode, @Size(max = 200) String note) {}
  public record CloseIn(@NotBlank @Pattern(regexp = MONEY, message = "Counted cash must be an amount with at most 2 decimals") String countedCash, UUID handoverTo, @Size(max = 300) String note) {}

  public record MovementView(UUID id, String kind, String amount, String reasonCode, String note, String createdBy, Instant createdAt) {}
  public record MethodTotal(String method, int count, String amount) {}
  /** Everything that moved the drawer. `expected` = opening + cash payments + cash tips + cash settlements + pay-ins - refunds - pay-outs - drops. */
  public record Totals(String openingFloat, String cashPayments, String cashTips, String cashSettlements, String payIns, String cashRefunds, String payOuts, String drops) {}
  /** `expectedCash` and `variance` are null while the shift is open and the viewer is the cashier: the cashier counts first, then sees the difference. */
  public record ShiftView(UUID id, UUID outletId, UUID cashierId, String cashierName, UUID deviceId, LocalDate businessDate, String status, Instant openedAt, Instant closedAt, String openingFloat,
      String countedCash, String expectedCash, String variance, String handoverTo, String closedBy, String note, Totals totals, List<MethodTotal> byMethod, List<MovementView> movements) {}
  public record ShiftSummary(UUID id, String cashierName, String status, LocalDate businessDate, Instant openedAt, Instant closedAt, String openingFloat, String countedCash, String expectedCash, String variance) {}
}
