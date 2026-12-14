package app.galla.purchasing;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Buying: purchase orders, goods receipts, vendor payments and returns (plan section 26.8). */
public final class PurchasingDtos {
  private PurchasingDtos() {}
  /** Quantity and price are in the item's purchase unit (for example per kg or per carton). */
  public record BuyLineIn(@NotNull UUID stockItemId, @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 10, fraction = 4) BigDecimal quantity,
      @NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 4) BigDecimal unitPrice, UUID poLineId) {}
  public record PoIn(@NotNull UUID outletId, @NotNull UUID vendorId, LocalDate expectedDate, @Size(max = 500) String notes, @NotEmpty @Size(max = 200) List<@Valid BuyLineIn> lines) {}
  public record PurchaseReasonIn(@NotBlank @Size(max = 300) String reason) {}
  public record PoLineView(UUID id, UUID stockItemId, String itemName, String purchaseUnit, BigDecimal orderedQty, BigDecimal unitPrice, BigDecimal receivedQty, BigDecimal lineAmount) {}
  public record PoView(UUID id, UUID outletId, String number, UUID vendorId, String vendorName, String status, LocalDate expectedDate, String notes, BigDecimal totalEstimate, Instant createdAt, Instant sentAt, String cancelledReason, List<PoLineView> lines) {}
  public record PoSummary(UUID id, String number, String vendorName, String status, LocalDate expectedDate, BigDecimal totalEstimate, Instant createdAt, int lineCount) {}

  public record GrnIn(@NotNull UUID outletId, @NotNull UUID vendorId, UUID poId, @Size(max = 60) String invoiceNumber, LocalDate invoiceDate, LocalDate dueDate,
      @DecimalMin("0") @Digits(integer = 12, fraction = 2) BigDecimal taxTotal, @DecimalMin("0") @Digits(integer = 12, fraction = 2) BigDecimal otherCharges,
      @Digits(integer = 6, fraction = 2) BigDecimal roundOff, @Size(max = 500) String notes, @NotEmpty @Size(max = 200) List<@Valid BuyLineIn> lines) {}
  public record GrnLineView(UUID id, UUID stockItemId, String itemName, String purchaseUnit, BigDecimal quantity, BigDecimal unitPrice, BigDecimal lineAmount, BigDecimal quantityBase, BigDecimal unitCostBase, BigDecimal priceChangePercent, boolean priceAlert) {}
  public record GrnView(UUID id, UUID outletId, String number, UUID vendorId, String vendorName, UUID poId, String poNumber, String status, String invoiceNumber, LocalDate invoiceDate, LocalDate dueDate,
      BigDecimal subtotal, BigDecimal taxTotal, BigDecimal otherCharges, BigDecimal roundOff, BigDecimal total, BigDecimal paid, String notes, Instant postedAt, String voidReason, List<GrnLineView> lines) {}
  public record GrnSummary(UUID id, String number, String vendorName, String status, String invoiceNumber, LocalDate invoiceDate, BigDecimal total, BigDecimal paid, Instant createdAt) {}

  public record AllocationIn(@NotNull UUID grnId, @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 12, fraction = 2) BigDecimal amount) {}
  public record VendorPaymentIn(@NotNull UUID vendorId, UUID outletId, LocalDate paidOn, @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 12, fraction = 2) BigDecimal amount,
      @NotBlank String method, @Size(max = 100) String reference, @Size(max = 50) List<@Valid AllocationIn> allocations) {}
  public record VendorPaymentView(UUID id, UUID vendorId, String vendorName, LocalDate paidOn, BigDecimal amount, BigDecimal allocated, String method, String reference, Instant voidedAt) {}
  public record PayableRow(UUID grnId, String grnNumber, UUID vendorId, String vendorName, String invoiceNumber, LocalDate invoiceDate, LocalDate dueDate, BigDecimal total, BigDecimal paid, BigDecimal balance, int daysOverdue) {}
  public record VendorDue(UUID vendorId, String vendorName, BigDecimal invoiced, BigDecimal paid, BigDecimal credits, BigDecimal balance, BigDecimal current, BigDecimal days1to30, BigDecimal days31to60, BigDecimal days61plus) {}
  public record Payables(LocalDate asOf, BigDecimal totalDue, List<VendorDue> vendors, List<PayableRow> invoices) {}

  public record ReturnLineIn(@NotNull UUID stockItemId, @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 10, fraction = 4) BigDecimal quantity) {}
  public record ReturnIn(@NotNull UUID outletId, @NotNull UUID vendorId, UUID grnId, @NotBlank @Size(max = 300) String reason, @NotEmpty @Size(max = 100) List<@Valid ReturnLineIn> lines) {}
  public record ReturnView(UUID id, String number, String vendorName, String reason, BigDecimal creditAmount, Instant postedAt) {}
}
