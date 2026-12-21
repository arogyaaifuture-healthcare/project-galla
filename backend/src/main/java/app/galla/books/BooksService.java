package app.galla.books;

import app.galla.books.BooksDtos.*;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** The books for an outlet: expenses in; day book, profit and loss, cash book, dues, GST position and plain-language checks out. */
public interface BooksService {
  ExpenseView addExpense(UUID tenant, UUID user, ExpenseIn in);
  List<ExpenseView> expenses(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  ExpenseView voidExpense(UUID tenant, UUID user, UUID id, String reason);
  DayBook dayBook(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  ProfitLoss profitLoss(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  CashBook cashBook(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  Dues dues(UUID tenant, UUID outlet);
  GstPosition gstPosition(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  /** A books report as CSV for the accountant. {@code kind} is expenses or day-book. Recorded in the activity log. */
  String csv(UUID tenant, UUID user, UUID outlet, String kind, LocalDate from, LocalDate to);
  /** The ZIP of GST working sheets, the sales register, expenses and day book for an accountant. Recorded in the activity log. */
  /** Tally Payment vouchers for the active expenses in the range. Recorded in the activity log. */
  String tallyExpenses(UUID tenant, UUID user, UUID outlet, LocalDate from, LocalDate to);
  byte[] caPack(UUID tenant, UUID user, UUID outlet, LocalDate from, LocalDate to);
  Checks checks(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
}
