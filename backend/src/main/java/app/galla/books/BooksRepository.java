package app.galla.books;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Books storage and the few queries that reach beyond bills and payments (those come from the accounting service). */
interface BooksRepository {
  boolean outletExists(UUID tenant, UUID outlet);
  String outletName(UUID tenant, UUID outlet);
  String outletCode(UUID tenant, UUID outlet);

  record Expense(UUID id, LocalDate date, String category, String vendor, BigDecimal amount, BigDecimal gst, String paidVia, String note, String billRef, boolean voided, String voidReason) {}
  record NewExpense(UUID tenant, UUID outlet, LocalDate date, String category, String vendor, BigDecimal amount, BigDecimal gst, String paidVia, String note, String billRef, UUID by) {}
  UUID insertExpense(NewExpense e);
  List<Expense> expenses(UUID tenant, UUID outlet, LocalDate from, LocalDate to, boolean includeVoided, int limit);
  Optional<Expense> expense(UUID tenant, UUID id);
  boolean voidExpense(UUID tenant, UUID id, UUID by, String reason, Instant now);
  /** Active expenses grouped by category: category, total without GST, GST. */
  record CategoryTotal(String category, BigDecimal net, BigDecimal gst) {}
  List<CategoryTotal> expenseTotals(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  /** Active expenses by how they were paid: method, total. */
  record MethodTotal(String method, BigDecimal total) {}
  List<MethodTotal> expensesByMethod(UUID tenant, UUID outlet, LocalDate from, LocalDate to);

  record Purchase(LocalDate date, String grn, String vendor, String invoice, BigDecimal subtotal, BigDecimal tax, BigDecimal total) {}
  List<Purchase> purchases(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  record VendorPay(LocalDate date, String vendor, String method, String reference, BigDecimal amount) {}
  List<VendorPay> vendorPayments(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  /** What the vendors credited us for returned goods in the dates. */
  BigDecimal purchaseReturns(UUID tenant, UUID outlet, LocalDate from, LocalDate to);

  record VendorBalance(UUID vendorId, String vendor, BigDecimal billed, BigDecimal paid, BigDecimal overdue, LocalDate oldestDue) {}
  List<VendorBalance> vendorBalances(UUID tenant, UUID outlet, LocalDate today);
  record CustomerBalance(String name, String phone, BigDecimal owes) {}
  List<CustomerBalance> customerBalances(UUID tenant, int limit);
  /** Business dates in the range for which the day was closed. */
  Set<LocalDate> closedDays(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  LocalDate today(UUID tenant, UUID outlet, Instant now);
}
