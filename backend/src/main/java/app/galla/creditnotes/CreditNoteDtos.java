package app.galla.creditnotes;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class CreditNoteDtos {
  private CreditNoteDtos() {}

  public record LineIn(@NotNull UUID billLineId, @NotBlank @Pattern(regexp = "^\\d{1,7}(\\.\\d{1,3})?$", message = "Quantity must be a number with at most 3 decimals") String quantity, Boolean restock) {}
  /** Return of part or all of a PAID bill. The money goes back by cash, or the cashier refunds card/UPI/other outside Galla and types the reference. */
  public record CreditNoteIn(@NotBlank @Size(max = 40) String reasonCode, @NotBlank @Size(min = 5, max = 300, message = "Say why in at least 5 characters") String reason,
      @NotNull @Pattern(regexp = "CASH|CARD|UPI|OTHER") String refundMethod, @Size(max = 60) String refundReference, @NotEmpty @Size(max = 100) List<@Valid LineIn> lines) {}

  public record NoteLine(UUID billLineId, String name, String quantity, String gross, String taxable, String tax, String total, boolean restock) {}
  public record NoteTax(String name, String ratePercent, String taxable, String tax) {}
  public record CreditNoteView(UUID id, String number, UUID billId, String billNumber, LocalDate businessDate, String reasonCode, String reason, String refundMethod, String refundReference,
      String taxableTotal, String taxTotal, String roundOff, String grandTotal, String approvedBy, String createdBy, Instant createdAt, List<NoteLine> lines, List<NoteTax> taxes) {}

  public record RefundableLine(UUID billLineId, int lineNo, String type, String name, String quantity, String refundedQuantity, String remainingQuantity, String unitPrice, String lineTotal, String refundedTotal) {}
  public record Refundable(UUID billId, String billNumber, String status, String grandTotal, String refundedTotal, String remainingTotal, List<String> paidWith, List<RefundableLine> lines) {}
}
