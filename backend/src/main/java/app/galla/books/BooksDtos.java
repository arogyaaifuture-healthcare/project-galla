package app.galla.books;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Shapes for the books: expenses in, and the day book, profit and loss, cash book, dues, GST position and checks out. Money is always text with two decimals. */
public final class BooksDtos {
  private BooksDtos() {}
  private static final String MONEY = "^\\d{1,10}(\\.\\d{1,2})?$";

  public record ExpenseIn(@NotNull UUID outletId, @NotNull LocalDate date, @NotBlank @Size(max = 40) String category, @Size(max = 80) String vendor,
      @NotNull @Pattern(regexp = MONEY) String amount, @Pattern(regexp = MONEY) String gst, @NotNull @Pattern(regexp = "CASH|UPI|CARD|BANK") String paidVia,
      @Size(max = 200) String note, @Size(max = 40) String billRef) {}
  public record VoidIn(@NotBlank @Size(min = 3, max = 200) String reason) {}
  public record ExpenseView(UUID id, String date, String category, String vendor, String amount, String gst, String paidVia, String note, String billRef, boolean voided, String voidReason) {}

  /** kind is SALE, REFUND, PURCHASE, VENDOR_PAYMENT or EXPENSE. */
  public record DayBookRow(String date, String kind, String ref, String party, String note, String amount) {}
  public record DayBookTotals(String sales, String refunds, String purchases, String vendorPaid, String expenses) {}
  public record DayBook(String from, String to, List<DayBookRow> rows, DayBookTotals totals) {}

  public record Line(String name, String amount) {}
  public record Compare(String income, String purchases, String expenses, String profit) {}
  public record ProfitLoss(String from, String to, String sales, String creditNotes, String income, String purchases, String purchaseReturns, String costOfPurchases,
      List<Line> expenses, String expensesTotal, String netProfit, String marginPercent, Compare previous, String previousFrom, String previousTo) {}

  public record CashRow(String method, String collected, String expenses, String vendorPaid, String net) {}
  public record CashBook(String from, String to, List<CashRow> rows, String net) {}

  public record VendorDue(UUID vendorId, String vendor, String billed, String paid, String outstanding, String overdue, String oldestDue) {}
  public record CustomerDue(String name, String phone, String owes) {}
  public record Dues(List<VendorDue> vendors, String vendorTotal, String vendorOverdue, List<CustomerDue> customers, String customerTotal) {}

  public record GstPosition(String from, String to, String outputTax, String creditNoteTax, String inputOnPurchases, String inputOnExpenses, String netPayable) {}

  /** severity is ALERT, WARN or INFO. */
  public record Finding(String severity, String title, String detail) {}
  public record Checks(String from, String to, List<Finding> findings) {}
}
