package app.galla.reporting;
import java.util.List;

/** Shapes returned by the reports. Money is always a string with two decimals; quantities drop trailing zeros. */
public final class ReportsDtos {
  private ReportsDtos() {}
  public record Sales(String subtotal, String discounts, String serviceCharge, String tax, String roundOff, String grandTotal) {}
  public record Bills(int count, int paidCount, int unpaidCount, int voidedCount, String voidedAmount) {}
  public record MethodAmount(String method, String amount) {}
  public record TypeAmount(String type, int bills, String amount) {}
  public record ItemSale(String name, String quantity, String amount) {}
  /** Complimentary bills grouped by the reason given, and coupons grouped by code. */
  public record OpenItemTotal(String name, String quantity, String amount) {}
  public record ReasonTotal(String reason, int bills, String listValue) {}
  public record CodeTotal(String code, int bills, String discount) {}
  /** What is not ordinary sales: free (NC) bills at list value, coupon discounts, and tips (money for staff, outside the bill). */
  public record Extras(int ncBills, String ncListValue, String ncTaxLiability, List<ReasonTotal> ncByReason, int couponBills, String couponDiscount, List<CodeTotal> couponsByCode,
                       String tipsTotal, String tipsCash, String tipsOther, int creditNotes, String creditNoteTotal, String packagingTotal, int openItemLines, String openItemsValue, List<OpenItemTotal> openItems,
                       String creditCharged, String creditSettled, String creditOutstanding) {}
  public record DailySales(String date, String outletId, int orders, int cancelledOrders, Bills bills, Sales sales, String collected, String outstanding,
                           List<MethodAmount> byPaymentMethod, List<TypeAmount> byOrderType, List<ItemSale> topItems, Extras extras) {}
  /** One order in the owner's history. bills and methods are comma-joined; billed is the live (non-void) bill total. */
  public record OrderRow(String id, int orderNo, String date, String createdAt, String orderType, String table, String status, String openedBy, int items, String subtotal, String bills, String billed, String paid, String methods) {}
  /** Money taken by one cashier with one payment method (the person who recorded the payment). */
  public record CashierPayment(String cashier, String method, int payments, String amount) {}
  public record DiscountRow(String date, String billNumber, String type, String value, String amount, String reason) {}
  public record VoidRow(String date, String billNumber, String amount, String reason, String voidedAt) {}
  public record HourRow(int hour, int bills, String amount) {}
  /** One outlet's numbers for the owner's all-outlets view. sales is the live (non-void) bill total, collected is what was paid on those bills. */
  public record OutletTotals(String outletId, String name, int orders, int cancelledOrders, int bills, int unpaidBills, int voidedBills, String sales, String collected) {}
  public record ChainOverview(String from, String to, int outlets, int orders, int bills, String sales, String collected, List<OutletTotals> byOutlet) {}
}
