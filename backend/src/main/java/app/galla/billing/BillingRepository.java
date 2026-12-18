package app.galla.billing;
import app.galla.billing.BillCalculator.TaxComponent;
import app.galla.billing.BillingDtos.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
/** Storage port for bills, bill lines and payments. Every method is tenant-scoped. */
public interface BillingRepository {
  record Settings(UUID outletId, String timezone, boolean pricesIncludeTax, String roundOffMode, BigDecimal serviceChargePercent, UUID serviceTaxProfileId, int fiscalYearStartMonth, BigDecimal cashierDiscountLimitPercent, boolean tipsEnabled, String ncTaxMode, String packagingMode, BigDecimal packagingFlat, List<String> packagingTypes, UUID packagingTaxProfileId) {}
  record OrderRow(UUID id, UUID outletId, int orderNo, String status, java.time.LocalDate businessDate, String orderType, UUID customerId) {}
  /** One order line waiting to be billed. A combo HEADER is never a bill line (its COMPONENT lines carry the money in {@code fixedAmount}); its packaging is still counted. */
  record Billable(UUID id, String name, BigDecimal quantity, BigDecimal unitPrice, UUID taxProfileId, String comboRole, UUID comboParent, BigDecimal fixedAmount, BigDecimal packaging) {}
  record NewBill(UUID outletId, UUID orderId, String fiscalYear, int seq, String number, boolean pricesIncludeTax, BigDecimal subtotal, String discountType, BigDecimal discountValue, BigDecimal discountTotal,
      String discountReason, BigDecimal serviceChargeTotal, BigDecimal taxTotal, BigDecimal beforeRoundOff, BigDecimal roundOff, BigDecimal grandTotal, String customerName, String customerPhone, UUID generatedBy, boolean paid,
      boolean complimentary, String ncReason, BigDecimal ncTaxLiability, UUID couponId, String couponCode, BigDecimal packagingTotal, String packagingKind, BigDecimal deliveryTotal) {}
  record BillRow(UUID id, UUID orderId, UUID outletId, String status, BigDecimal grandTotal, String billNumber) {}
  record NewPayment(UUID outletId, UUID billId, String method, BigDecimal amount, BigDecimal tendered, BigDecimal change, String reference, UUID by, UUID shiftId, BigDecimal tip, UUID tipStaff, UUID customerId, Integer loyaltyPoints) {
    NewPayment(UUID outletId, UUID billId, String method, BigDecimal amount, BigDecimal tendered, BigDecimal change, String reference, UUID by, UUID shiftId, BigDecimal tip, UUID tipStaff) { this(outletId, billId, method, amount, tendered, change, reference, by, shiftId, tip, tipStaff, null, null); }
  }

  record UpiAccount(UUID id, String label, String vpa, String payeeName) {}
  record PendingPayment(UUID id, UUID billId, UUID outletId, String method, BigDecimal amount, String status, java.time.Instant expiresAt) {}
  /** The chosen account, or the outlet's default one if {@code accountId} is null. Empty if it is missing, switched off, belongs to another outlet or has no UPI ID. */
  Optional<UpiAccount> usableAccount(UUID tenant, UUID outlet, UUID accountId);
  UUID insertPendingUpi(UUID tenant, UUID outlet, UUID bill, BigDecimal amount, String qrPayload, java.time.Instant expiresAt, UUID account, UUID by, UUID shiftId, BigDecimal tip, UUID tipStaff);
  /** Marks any waiting UPI payment of the bill as failed (a new QR replaces it). Returns how many. */
  int failPending(UUID tenant, UUID bill);
  Optional<PendingPayment> payment(UUID tenant, UUID id);
  void confirmUpi(UUID tenant, UUID payment, UUID by, String reference);
  void setPaymentStatus(UUID tenant, UUID payment, String status);
  /** Turns waiting UPI payments past their time into EXPIRED. Returns how many. */
  int expirePending(java.time.Instant now);
  /** True when the user exists in this tenant and is switched on (a tip can only go to a working staff member). */
  boolean activeUser(UUID tenant, UUID user);
  List<TipStaffView> tipStaff(UUID tenant);
  Optional<Settings> settings(UUID tenant, UUID outlet);
  Optional<OrderRow> lockOrder(UUID tenant, UUID order);
  Optional<OrderRow> order(UUID tenant, UUID order);
  List<Billable> billable(UUID tenant, UUID order);
  /** True when a live (not void) bill of this order already carries the flat packaging charge. */
  boolean flatPackagingBilled(UUID tenant, UUID order);
  List<TaxComponent> taxComponents(UUID tenant, UUID profile);
  int nextBillSeq(UUID outlet, String series, String fiscalYear);
  UUID insertBill(UUID tenant, NewBill bill);
  void insertLine(UUID tenant, UUID bill, BillCalculator.BillLine line);

  Optional<BillView> bill(UUID tenant, UUID id);
  List<BillView> billsForOrder(UUID tenant, UUID order);
  Optional<BillRow> lockBill(UUID tenant, UUID id);
  BigDecimal paidSoFar(UUID tenant, UUID bill);
  UUID insertPayment(UUID tenant, NewPayment p);
  void markPaid(UUID tenant, UUID bill, BigDecimal amountPaid);
  void setAmountPaid(UUID tenant, UUID bill, BigDecimal amountPaid);
  void voidBill(UUID tenant, UUID bill, UUID by, String reason);
  void refundPayments(UUID tenant, UUID bill);

  int activeItemCount(UUID tenant, UUID order);
  int billedActiveItemCount(UUID tenant, UUID order);
  int unpaidBillCount(UUID tenant, UUID order);
  void setOrderStatus(UUID tenant, UUID order, String status);
  Optional<String> orderStatus(UUID tenant, UUID order);
}
