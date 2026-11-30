package app.galla.billing;
import app.galla.billing.BillCalculator.TaxComponent;
import app.galla.billing.BillingDtos.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
/** Storage port for bills, bill lines and payments. Every method is tenant-scoped. */
public interface BillingRepository {
  record Settings(UUID outletId, String timezone, boolean pricesIncludeTax, String roundOffMode, BigDecimal serviceChargePercent, UUID serviceTaxProfileId, int fiscalYearStartMonth, BigDecimal cashierDiscountLimitPercent) {}
  record OrderRow(UUID id, UUID outletId, int orderNo, String status) {}
  record Billable(UUID id, String name, BigDecimal quantity, BigDecimal unitPrice, UUID taxProfileId) {}
  record NewBill(UUID outletId, UUID orderId, String fiscalYear, int seq, String number, boolean pricesIncludeTax, BigDecimal subtotal, String discountType, BigDecimal discountValue, BigDecimal discountTotal,
      String discountReason, BigDecimal serviceChargeTotal, BigDecimal taxTotal, BigDecimal beforeRoundOff, BigDecimal roundOff, BigDecimal grandTotal, String customerName, String customerPhone, UUID generatedBy, boolean paid) {}
  record BillRow(UUID id, UUID orderId, UUID outletId, String status, BigDecimal grandTotal, String billNumber) {}
  record NewPayment(UUID outletId, UUID billId, String method, BigDecimal amount, BigDecimal tendered, BigDecimal change, String reference, UUID by) {}

  Optional<Settings> settings(UUID tenant, UUID outlet);
  Optional<OrderRow> lockOrder(UUID tenant, UUID order);
  Optional<OrderRow> order(UUID tenant, UUID order);
  List<Billable> billable(UUID tenant, UUID order);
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
