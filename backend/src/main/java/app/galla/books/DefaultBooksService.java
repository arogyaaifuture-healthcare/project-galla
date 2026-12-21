package app.galla.books;

import app.galla.accounting.AccountingDtos.GstSummary;
import app.galla.accounting.AccountingService;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.books.BooksDtos.*;
import app.galla.books.BooksRepository.Expense;
import app.galla.common.ApiException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultBooksService implements BooksService {
  static final int MAX_DAYS = 366;
  private static final BigDecimal ZERO = BigDecimal.ZERO;
  private final BooksRepository repo; private final AccountingService acct; private final AuditLog audit; private final Clock clock;
  DefaultBooksService(BooksRepository repo, AccountingService acct, AuditLog audit, Clock clock) { this.repo = repo; this.acct = acct; this.audit = audit; this.clock = clock; }

  private static ApiException bad(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }
  private static BigDecimal m(String s) { return s == null || s.isBlank() ? ZERO : new BigDecimal(s); }
  private static String s(BigDecimal v) { return (v == null ? ZERO : v).setScale(2, RoundingMode.HALF_UP).toPlainString(); }
  private static String rupees(BigDecimal v) { return "₹" + NumberFormat.getIntegerInstance(Locale.of("en", "IN")).format(v.setScale(0, RoundingMode.HALF_UP)); }
  private static BigDecimal sum(Iterable<BigDecimal> l) { var t = ZERO; for (var x : l) t = t.add(x == null ? ZERO : x); return t; }

  private void outlet(UUID t, UUID o) { if (!repo.outletExists(t, o)) throw ApiException.notFound("Outlet"); }
  private void range(UUID t, UUID o, LocalDate from, LocalDate to) {
    outlet(t, o);
    if (from == null || to == null) throw bad("DATES_REQUIRED", "Choose the first and last date.");
    if (to.isBefore(from)) throw bad("DATES_BACKWARDS", "The last date is before the first date.");
    if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS) throw bad("RANGE_TOO_LONG", "Choose at most one year at a time.");
  }
  private static ExpenseView view(Expense e) { return new ExpenseView(e.id(), e.date().toString(), e.category(), e.vendor(), s(e.amount()), s(e.gst()), e.paidVia(), e.note(), e.billRef(), e.voided(), e.voidReason()); }
  private static String clean(String x) { return x == null || x.isBlank() ? null : x.trim(); }

  @Override @Transactional public ExpenseView addExpense(UUID t, UUID u, ExpenseIn in) {
    outlet(t, in.outletId());
    var amount = new BigDecimal(in.amount()); var gst = in.gst() == null || in.gst().isBlank() ? ZERO : new BigDecimal(in.gst());
    if (amount.signum() <= 0) throw bad("AMOUNT_REQUIRED", "Enter an amount above zero.");
    if (gst.compareTo(amount) > 0) throw bad("GST_TOO_HIGH", "The GST part cannot be more than the amount.");
    var today = repo.today(t, in.outletId(), clock.instant());
    if (in.date().isAfter(today)) throw bad("FUTURE_DATE", "The date is in the future.");
    if (in.date().isBefore(today.minusYears(2))) throw bad("DATE_TOO_OLD", "That date is more than two years back.");
    var category = in.category().trim();
    if (category.isEmpty()) throw bad("CATEGORY_REQUIRED", "Choose or type a category.");
    var id = repo.insertExpense(new BooksRepository.NewExpense(t, in.outletId(), in.date(), category, clean(in.vendor()), amount, gst, in.paidVia(), clean(in.note()), clean(in.billRef()), u));
    audit.record(AuditEvent.tenantUser(t, u, "EXPENSE_ADDED", "expense", id, Map.of("category", category, "amount", s(amount), "paidVia", in.paidVia(), "date", in.date().toString())));
    return view(repo.expense(t, id).orElseThrow());
  }
  @Override @Transactional(readOnly = true) public List<ExpenseView> expenses(UUID t, UUID o, LocalDate from, LocalDate to) {
    range(t, o, from, to);
    return repo.expenses(t, o, from, to, true, 2000).stream().map(DefaultBooksService::view).toList();
  }
  @Override @Transactional public ExpenseView voidExpense(UUID t, UUID u, UUID id, String reason) {
    var e = repo.expense(t, id).orElseThrow(() -> ApiException.notFound("Expense"));
    if (e.voided()) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_VOIDED", "This expense was already cancelled.");
    if (!repo.voidExpense(t, id, u, reason.trim(), clock.instant())) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_VOIDED", "This expense was already cancelled.");
    audit.record(AuditEvent.tenantUser(t, u, "EXPENSE_VOIDED", "expense", id, Map.of("category", e.category(), "amount", s(e.amount()), "reason", reason.trim())));
    return view(repo.expense(t, id).orElseThrow());
  }

  @Override @Transactional(readOnly = true) public DayBook dayBook(UUID t, UUID o, LocalDate from, LocalDate to) {
    range(t, o, from, to);
    var rows = new ArrayList<DayBookRow>();
    var sales = ZERO; var refunds = ZERO; var purchases = ZERO; var vendorPaid = ZERO; var expenses = ZERO;
    for (var r : acct.register(t, o, from, to)) {
      if (!"PAID".equals(r.status())) continue;
      rows.add(new DayBookRow(r.date(), "SALE", r.billNumber(), r.customer() == null || r.customer().isBlank() ? "Walk-in" : r.customer(), "Paid by " + r.paidBy(), s(m(r.total()))));
      sales = sales.add(m(r.total()));
    }
    for (var c : acct.creditNotes(t, o, from, to)) { rows.add(new DayBookRow(c.date(), "REFUND", c.number(), "Bill " + c.billNumber(), c.reason() + " · by " + c.refundMethod(), s(m(c.total())))); refunds = refunds.add(m(c.total())); }
    for (var p : repo.purchases(t, o, from, to)) { rows.add(new DayBookRow(p.date().toString(), "PURCHASE", p.invoice() == null || p.invoice().isBlank() ? p.grn() : p.invoice(), p.vendor(), "Stock received " + p.grn(), s(p.total()))); purchases = purchases.add(p.total()); }
    for (var p : repo.vendorPayments(t, o, from, to)) { rows.add(new DayBookRow(p.date().toString(), "VENDOR_PAYMENT", p.reference() == null ? "" : p.reference(), p.vendor(), "Paid by " + p.method(), s(p.amount()))); vendorPaid = vendorPaid.add(p.amount()); }
    for (var e : repo.expenses(t, o, from, to, false, 5000)) { rows.add(new DayBookRow(e.date().toString(), "EXPENSE", e.billRef() == null ? "" : e.billRef(), e.vendor() == null ? e.category() : e.vendor(), e.category() + (e.note() == null ? "" : " · " + e.note()) + " · by " + e.paidVia(), s(e.amount()))); expenses = expenses.add(e.amount()); }
    rows.sort(Comparator.comparing(DayBookRow::date).thenComparing(DayBookRow::kind).thenComparing(DayBookRow::ref));
    return new DayBook(from.toString(), to.toString(), rows, new DayBookTotals(s(sales), s(refunds), s(purchases), s(vendorPaid), s(expenses)));
  }

  /** Income, stock bought, running costs and profit for a set of dates (all without GST). */
  private record Fig(BigDecimal sales, BigDecimal credits, BigDecimal purchases, BigDecimal returns, List<BooksRepository.CategoryTotal> expenses) {
    BigDecimal income() { return sales.subtract(credits); }
    BigDecimal cost() { return purchases.subtract(returns); }
    BigDecimal expenseTotal() { return sum(expenses.stream().map(BooksRepository.CategoryTotal::net).toList()); }
    BigDecimal profit() { return income().subtract(cost()).subtract(expenseTotal()); }
  }
  private Fig fig(UUID t, UUID o, LocalDate from, LocalDate to) {
    GstSummary g = acct.gstSummary(t, o, from, to);
    return new Fig(m(g.totalTaxable()), m(g.creditNotes().taxable()), sum(repo.purchases(t, o, from, to).stream().map(BooksRepository.Purchase::subtotal).toList()), repo.purchaseReturns(t, o, from, to), repo.expenseTotals(t, o, from, to));
  }

  @Override @Transactional(readOnly = true) public ProfitLoss profitLoss(UUID t, UUID o, LocalDate from, LocalDate to) {
    range(t, o, from, to);
    var f = fig(t, o, from, to);
    long len = ChronoUnit.DAYS.between(from, to) + 1; var pf = from.minusDays(len); var pt = from.minusDays(1);
    var p = fig(t, o, pf, pt);
    var margin = f.income().signum() > 0 ? f.profit().multiply(BigDecimal.valueOf(100)).divide(f.income(), 1, RoundingMode.HALF_UP).toPlainString() : "0.0";
    return new ProfitLoss(from.toString(), to.toString(), s(f.sales()), s(f.credits()), s(f.income()), s(f.purchases()), s(f.returns()), s(f.cost()),
        f.expenses().stream().map(x -> new Line(x.category(), s(x.net()))).toList(), s(f.expenseTotal()), s(f.profit()), margin,
        new Compare(s(p.income()), s(p.cost()), s(p.expenseTotal()), s(p.profit())), pf.toString(), pt.toString());
  }

  private static String bucket(String vendorMethod) { return switch (vendorMethod) { case "CASH", "UPI", "CARD" -> vendorMethod; default -> "BANK"; }; }
  @Override @Transactional(readOnly = true) public CashBook cashBook(UUID t, UUID o, LocalDate from, LocalDate to) {
    range(t, o, from, to);
    var in = new LinkedHashMap<String, BigDecimal>(); var ex = new LinkedHashMap<String, BigDecimal>(); var vp = new LinkedHashMap<String, BigDecimal>();
    for (var k : List.of("CASH", "UPI", "CARD", "BANK")) { in.put(k, ZERO); ex.put(k, ZERO); vp.put(k, ZERO); }
    for (var x : acct.settlement(t, o, from, to).methods()) { in.merge(x.method(), m(x.net()), BigDecimal::add); ex.putIfAbsent(x.method(), ZERO); vp.putIfAbsent(x.method(), ZERO); }
    for (var x : repo.expensesByMethod(t, o, from, to)) ex.merge(x.method(), x.total(), BigDecimal::add);
    for (var x : repo.vendorPayments(t, o, from, to)) vp.merge(bucket(x.method()), x.amount(), BigDecimal::add);
    var rows = new ArrayList<CashRow>(); var net = ZERO;
    for (var k : in.keySet()) {
      var n = in.get(k).subtract(ex.getOrDefault(k, ZERO)).subtract(vp.getOrDefault(k, ZERO));
      if (n.signum() == 0 && in.get(k).signum() == 0 && ex.getOrDefault(k, ZERO).signum() == 0 && vp.getOrDefault(k, ZERO).signum() == 0) continue;
      rows.add(new CashRow(k, s(in.get(k)), s(ex.getOrDefault(k, ZERO)), s(vp.getOrDefault(k, ZERO)), s(n))); net = net.add(n);
    }
    return new CashBook(from.toString(), to.toString(), rows, s(net));
  }

  @Override @Transactional(readOnly = true) public Dues dues(UUID t, UUID o) {
    outlet(t, o);
    var today = repo.today(t, o, clock.instant());
    var vendors = new ArrayList<VendorDue>(); var total = ZERO; var overdue = ZERO;
    for (var v : repo.vendorBalances(t, o, today)) {
      var out = v.billed().subtract(v.paid());
      if (out.signum() == 0 && v.overdue().signum() == 0) continue;
      vendors.add(new VendorDue(v.vendorId(), v.vendor(), s(v.billed()), s(v.paid()), s(out), s(v.overdue()), v.oldestDue() == null ? null : v.oldestDue().toString())); total = total.add(out); overdue = overdue.add(v.overdue());
    }
    vendors.sort(Comparator.comparing((VendorDue v) -> new BigDecimal(v.outstanding())).reversed());
    var customers = repo.customerBalances(t, 200).stream().map(c -> new CustomerDue(c.name(), c.phone(), s(c.owes()))).toList();
    return new Dues(vendors, s(total), s(overdue), customers, s(sum(customers.stream().map(c -> new BigDecimal(c.owes())).toList())));
  }

  @Override @Transactional(readOnly = true) public GstPosition gstPosition(UUID t, UUID o, LocalDate from, LocalDate to) {
    range(t, o, from, to);
    var g = acct.gstSummary(t, o, from, to);
    var out = m(g.totalTax()); var cn = m(g.creditNotes().tax());
    var inP = sum(repo.purchases(t, o, from, to).stream().map(BooksRepository.Purchase::tax).toList());
    var inE = sum(repo.expenseTotals(t, o, from, to).stream().map(BooksRepository.CategoryTotal::gst).toList());
    return new GstPosition(from.toString(), to.toString(), s(out), s(cn), s(inP), s(inE), s(out.subtract(cn).subtract(inP).subtract(inE)));
  }

  @Override @Transactional(readOnly = true) public Checks checks(UUID t, UUID o, LocalDate from, LocalDate to) {
    range(t, o, from, to);
    var found = new ArrayList<Finding>();
    var reg = acct.register(t, o, from, to);
    var paid = reg.stream().filter(r -> "PAID".equals(r.status())).toList();
    long voids = reg.stream().filter(r -> "VOID".equals(r.status())).count();
    var billed = sum(paid.stream().map(r -> m(r.total())).toList());
    var f = fig(t, o, from, to);
    var today = repo.today(t, o, clock.instant());

    // Net loss and cost levels
    if (f.income().signum() > 0 && f.profit().signum() < 0) found.add(new Finding("ALERT", "Loss in these dates", "Income was " + rupees(f.income()) + " but stock and running costs were " + rupees(f.cost().add(f.expenseTotal())) + ". Check that every cost is entered once and the prices cover them."));
    if (f.income().signum() > 0 && f.cost().multiply(BigDecimal.valueOf(100)).compareTo(f.income().multiply(BigDecimal.valueOf(45))) > 0) found.add(new Finding("WARN", "Stock bought is high compared to sales", "You bought " + rupees(f.cost()) + " of stock against " + rupees(f.income()) + " of sales (" + f.cost().multiply(BigDecimal.valueOf(100)).divide(f.income(), 0, RoundingMode.HALF_UP) + "%). It can be normal after stocking up; if it stays high, look for waste or prices that are too low."));
    if (f.income().signum() > 0 && f.expenses().isEmpty()) found.add(new Finding("INFO", "No running costs entered", "Add rent, salaries, electricity and other costs under Expenses so that the profit shown is real."));
    var other = f.expenses().stream().filter(x -> x.category().equalsIgnoreCase("other")).map(BooksRepository.CategoryTotal::net).reduce(ZERO, BigDecimal::add);
    if (f.expenseTotal().signum() > 0 && other.multiply(BigDecimal.valueOf(100)).compareTo(f.expenseTotal().multiply(BigDecimal.valueOf(25))) > 0) found.add(new Finding("INFO", "Too many costs under Other", rupees(other) + " is under Other. Giving each cost a proper category makes the profit report easier to read."));

    // Costs that jumped compared to the dates just before
    long len = ChronoUnit.DAYS.between(from, to) + 1; var before = repo.expenseTotals(t, o, from.minusDays(len), from.minusDays(1));
    for (var x : f.expenses()) {
      var was = before.stream().filter(b -> b.category().equalsIgnoreCase(x.category())).map(BooksRepository.CategoryTotal::net).findFirst().orElse(ZERO);
      if (was.signum() > 0 && x.net().compareTo(BigDecimal.valueOf(1000)) > 0 && x.net().compareTo(was.multiply(new BigDecimal("1.5"))) > 0)
        found.add(new Finding("WARN", x.category() + " went up", x.category() + " was " + rupees(x.net()) + " against " + rupees(was) + " in the same number of days before. Check for a double entry or a new bill."));
    }

    // Discounts, voids, collections
    var taxable = sum(paid.stream().map(r -> m(r.taxable())).toList()); var disc = sum(paid.stream().map(r -> m(r.discount())).toList());
    if (disc.signum() > 0 && taxable.add(disc).signum() > 0 && disc.multiply(BigDecimal.valueOf(100)).compareTo(taxable.add(disc).multiply(BigDecimal.valueOf(10))) > 0)
      found.add(new Finding("WARN", "Discounts are above 10% of sales", rupees(disc) + " was given as discount on " + rupees(taxable.add(disc)) + " of sales. Look at who gave them and why (Reports → Discounts)."));
    if (voids > 0 && reg.size() > 0) found.add(new Finding(voids * 100 > reg.size() * 5L ? "WARN" : "INFO", voids + " cancelled bill" + (voids == 1 ? "" : "s"), "Cancelled bills are not in the sales. If there are many, ask who cancelled them and why."));
    var collected = acct.settlement(t, o, from, to).methods().stream().map(x -> m(x.net())).reduce(ZERO, BigDecimal::add);
    var gap = billed.subtract(collected);
    if (gap.abs().compareTo(BigDecimal.ONE) > 0) found.add(new Finding("WARN", "Bills and payments do not match", "Paid bills add up to " + rupees(billed) + " but payments received (after refunds) add up to " + rupees(collected) + ", a difference of " + rupees(gap.abs()) + ". Credit given to customers, bills paid in another range or a missing payment can cause this."));

    // Days with sales that were never closed
    var closed = repo.closedDays(t, o, from, to); var sold = new java.util.TreeSet<LocalDate>();
    for (var r : paid) sold.add(LocalDate.parse(r.date()));
    var open = sold.stream().filter(d -> d.isBefore(today) && !closed.contains(d)).toList();
    if (!open.isEmpty()) found.add(new Finding("WARN", open.size() + " day" + (open.size() == 1 ? "" : "s") + " with sales not closed", "Close the day so the cash is counted: " + open.stream().limit(5).map(LocalDate::toString).reduce((a, b) -> a + ", " + b).orElse("") + (open.size() > 5 ? " and more" : "") + "."));

    // Money owed
    var dues = dues(t, o);
    if (new BigDecimal(dues.vendorOverdue()).signum() > 0) found.add(new Finding("ALERT", "Vendor bills are overdue", rupees(new BigDecimal(dues.vendorOverdue())) + " is past its due date. Pay or record the payment under Stock → Vendor payments."));
    else if (new BigDecimal(dues.vendorTotal()).signum() > 0) found.add(new Finding("INFO", "You owe vendors", rupees(new BigDecimal(dues.vendorTotal())) + " is due to vendors, none of it overdue yet."));
    if (new BigDecimal(dues.customerTotal()).signum() > 0) found.add(new Finding("INFO", "Customers owe you", rupees(new BigDecimal(dues.customerTotal())) + " is pending from " + dues.customers().size() + " customer" + (dues.customers().size() == 1 ? "" : "s") + ". Collect it from Guests → Customers."));

    var gstPos = gstPosition(t, o, from, to);
    if (new BigDecimal(gstPos.netPayable()).signum() > 0) found.add(new Finding("INFO", "GST to pay (estimate)", "About " + rupees(new BigDecimal(gstPos.netPayable())) + " after your input tax. Your accountant decides what can be claimed."));

    if (found.isEmpty()) found.add(new Finding("INFO", "Nothing needs your attention", "No problems found in these dates."));
    var order = Map.of("ALERT", 0, "WARN", 1, "INFO", 2);
    found.sort(Comparator.comparingInt(x -> order.get(x.severity())));
    return new Checks(from.toString(), to.toString(), found);
  }

  /** A cell for a spreadsheet: quoted when needed, and a leading = + - @ is defused so it never runs as a formula. */
  private static String cell(String v) {
    if (v == null) return "";
    var x = v.replace("\r", " ").replace("\n", " ");
    if (!x.isEmpty() && "=+-@\t".indexOf(x.charAt(0)) >= 0 && !x.matches("-?\\d+(\\.\\d+)?")) x = "'" + x;
    return x.contains(",") || x.contains("\"") ? "\"" + x.replace("\"", "\"\"") + "\"" : x;
  }
  private static String line(String... c) { var b = new StringBuilder(); for (int i = 0; i < c.length; i++) b.append(i == 0 ? "" : ",").append(cell(c[i])); return b.append("\r\n").toString(); }

  @Override @Transactional public String csv(UUID t, UUID u, UUID o, String kind, LocalDate from, LocalDate to) {
    range(t, o, from, to);
    var b = new StringBuilder("\uFEFF");
    switch (kind) {
      case "expenses" -> {
        b.append(line("Date", "Category", "Paid to", "Amount", "GST included", "Paid by", "Bill number", "Note", "Status", "Cancel reason"));
        for (var e : repo.expenses(t, o, from, to, true, 5000)) b.append(line(e.date().toString(), e.category(), e.vendor(), s(e.amount()), s(e.gst()), e.paidVia(), e.billRef(), e.note(), e.voided() ? "CANCELLED" : "ACTIVE", e.voidReason()));
      }
      case "day-book" -> {
        b.append(line("Date", "Type", "Reference", "Party", "Details", "Amount"));
        for (var r : dayBook(t, o, from, to).rows()) b.append(line(r.date(), r.kind(), r.ref(), r.party(), r.note(), r.amount()));
      }
      default -> throw bad("UNKNOWN_REPORT", "Choose expenses or day-book.");
    }
    audit.record(AuditEvent.tenantUser(t, u, "BOOKS_EXPORT", "outlet", o, Map.of("kind", kind, "from", from.toString(), "to", to.toString())));
    return b.toString();
  }

  @Override @Transactional public String tallyExpenses(UUID t, UUID u, UUID o, LocalDate from, LocalDate to) {
    range(t, o, from, to);
    var xml = tallyExpensesXml(t, o, from, to);
    audit.record(AuditEvent.tenantUser(t, u, "ACCOUNTING_EXPORT", "outlet", o, Map.of("report", "tally-expenses", "from", from.toString(), "to", to.toString())));
    return xml;
  }
  private String tallyExpensesXml(UUID t, UUID o, LocalDate from, LocalDate to) {
    var settings = acct.settings(t);
    var cash = settings.ledgers().getOrDefault("cash", "Cash");
    return TallyExpenses.xml(settings.companyName(), repo.outletCode(t, o), cash, repo.expenses(t, o, from, to, false, 5000));
  }

  @Override @Transactional public byte[] caPack(UUID t, UUID u, UUID o, LocalDate from, LocalDate to) {
    range(t, o, from, to);
    var gst = acct.gstSummary(t, o, from, to);
    var pack = CaPack.build(new CaPack.Input(from, to, repo.outletName(t, o), gst, acct.register(t, o, from, to), acct.creditNotes(t, o, from, to), gstPosition(t, o, from, to),
        acct.csv(t, u, o, "register", from, to), csv(t, u, o, "expenses", from, to), csv(t, u, o, "day-book", from, to), tallyExpensesXml(t, o, from, to)));
    audit.record(AuditEvent.tenantUser(t, u, "CA_PACK_EXPORT", "outlet", o, Map.of("from", from.toString(), "to", to.toString())));
    return pack;
  }
}
