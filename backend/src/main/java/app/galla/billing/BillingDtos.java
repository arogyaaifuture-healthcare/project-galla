package app.galla.billing;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
public final class BillingDtos {
  private BillingDtos() {}
  private static final String MONEY = "^\\d{1,10}(\\.\\d{1,2})?$";
  /** Which lines to bill (null/empty = every unbilled active line) and an optional discount; used by both preview and generate. */
  public record BillIn(@Size(max = 200) List<UUID> orderItemIds, @Pattern(regexp = "PERCENT|AMOUNT") String discountType,
      @Pattern(regexp = "^\\d{1,10}(\\.\\d{1,3})?$", message = "Discount must be a number") String discountValue,
      @Size(max = 200) String discountReason, @Size(max = 80) String customerName, @Pattern(regexp = "^[0-9+ \\-]{6,20}$", message = "Phone number looks wrong") String customerPhone,
      @Size(max = 24) String couponCode, Boolean complimentary, @Size(max = 40) String ncReasonCode) {}
  /** A working staff member a guest can tip; cashiers cannot list users, so this small list is offered to them. */
  public record TipStaffView(UUID id, String name, String role) {}
  public record VoidIn(@NotBlank @Size(min = 5, max = 200, message = "Give a reason of at least 5 characters") String reason) {}
  public record PaymentIn(@NotNull @Pattern(regexp = "CASH|CARD|UPI|OTHER|ON_ACCOUNT|LOYALTY") String method, @NotBlank @Pattern(regexp = MONEY, message = "Amount must have at most 2 decimals") String amount,
      @Pattern(regexp = MONEY, message = "Tendered amount must have at most 2 decimals") String tenderedAmount, @Size(max = 60) String reference,
      @Pattern(regexp = MONEY, message = "Tip must have at most 2 decimals") String tipAmount, UUID tipStaffId) {}

  public record UpiQrIn(UUID paymentAccountId, @Pattern(regexp = MONEY, message = "Tip must have at most 2 decimals") String tipAmount, UUID tipStaffId) {}
  public record ConfirmIn(@Size(max = 60) String reference) {}
  /** What the cashier's screen needs: the link to draw as a QR (amount locked to the balance), who gets paid, and when it stops being valid. */
  public record UpiQr(UUID paymentId, String qrPayload, String amount, Instant expiresAt, String confirmation, String accountLabel, String payeeName, String upiId, String tipAmount, String qrAmount) {}

  public record TaxPartView(String name, String ratePercent, String amount) {}
  public record BillLineView(int lineNo, String type, UUID orderItemId, String name, String quantity, String unitPrice, String gross, String discount, String taxable, String tax, String total, String hsn, List<TaxPartView> taxes) {}
  /** Seller details snapshotted when the bill was generated; reprints use these, not today's settings. */
  public record BillHeader(String documentTitle, String legalName, String gstin, String fssai, String stateCode, boolean printHsn) {}
  public record PaymentView(UUID id, String method, String amount, String tenderedAmount, String changeAmount, String status, String reference, Instant createdAt, String tipAmount, String tipStaffName) {}
  /** A bill that has not been saved: the same numbers generate would store. */
  public record BillPreview(boolean pricesIncludeTax, String subtotal, String discountTotal, String serviceChargeTotal, String taxTotal, String totalBeforeRoundOff, String roundOff, String grandTotal,
      List<BillLineView> lines, List<TaxPartView> taxSummary, String couponCode, boolean complimentary, String ncTaxLiability) {}
  public record BillView(UUID id, UUID orderId, int orderNo, String billNumber, String status, Instant generatedAt, Instant paidAt, boolean pricesIncludeTax, String subtotal, String discountType, String discountValue,
      String discountTotal, String discountReason, String serviceChargeTotal, String taxTotal, String roundOff, String grandTotal, String amountPaid, String remaining, String customerName, String customerPhone,
      String voidReason, List<BillLineView> lines, List<TaxPartView> taxSummary, List<PaymentView> payments, BillHeader header,
      String couponCode, boolean complimentary, String ncReasonCode, String ncTaxLiability, String tipTotal) {}
}
