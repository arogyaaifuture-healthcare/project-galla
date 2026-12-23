package app.galla.reporting;
import app.galla.common.ApiException;
import app.galla.common.BusinessDate;
import app.galla.common.Money;
import app.galla.reporting.ReportsDtos.*;
import app.galla.reporting.ReportsRepository.OutletClock;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
class DefaultReportsService implements ReportsService {
  static final int MAX_DAYS = 366;
  private final ReportsRepository repo; private final Clock clock;
  DefaultReportsService(ReportsRepository repo, Clock clock) { this.repo = repo; this.clock = clock; }

  private static ApiException bad(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }
  private OutletClock clockOf(UUID t, UUID outlet) { return repo.outletClock(t, outlet).orElseThrow(() -> ApiException.notFound("Outlet")); }
  private LocalDate today(OutletClock c) { return BusinessDate.of(clock.instant(), c.timezone(), c.dayStartHour()); }
  private static LocalDate parse(String s, String field) {
    try { return LocalDate.parse(s.trim()); } catch (DateTimeParseException | NullPointerException e) { throw bad("BAD_DATE", field + " must be a date like 2026-12-31"); }
  }
  private LocalDate day(OutletClock c, String date) { return date == null || date.isBlank() ? today(c) : parse(date, "date"); }
  private LocalDate[] range(OutletClock c, String from, String to) {
    LocalDate f = from == null || from.isBlank() ? today(c) : parse(from, "from"); LocalDate e = to == null || to.isBlank() ? f : parse(to, "to");
    if (e.isBefore(f)) throw bad("BAD_RANGE", "The end date is before the start date");
    if (ChronoUnit.DAYS.between(f, e) + 1 > MAX_DAYS) throw bad("RANGE_TOO_LONG", "Choose a range of at most " + MAX_DAYS + " days");
    return new LocalDate[] {f, e};
  }
  private static String money(BigDecimal v) { return Money.round(v).toPlainString(); }

  @Override public ChainOverview chain(UUID t, String from, String to) {
    var outlets = repo.activeOutlets(t);
    var rows = new ArrayList<OutletTotals>(); int orders = 0, bills = 0; BigDecimal sales = BigDecimal.ZERO, got = BigDecimal.ZERO; LocalDate first = null, last = null;
    for (var o : outlets) {
      var r = range(o.clock(), from, to); if (first == null) { first = r[0]; last = r[1]; }
      var s = repo.summary(t, o.id(), r[0], r[1]);
      rows.add(new OutletTotals(o.id().toString(), o.name(), s.orders(), repo.cancelledOrders(t, o.id(), r[0], r[1]), s.bills(), s.bills() - s.paid(), s.voided(), money(s.grandTotal()), money(s.amountPaid())));
      orders += s.orders(); bills += s.bills(); sales = sales.add(s.grandTotal()); got = got.add(s.amountPaid());
    }
    return new ChainOverview(first == null ? "" : first.toString(), last == null ? "" : last.toString(), outlets.size(), orders, bills, money(sales), money(got), rows);
  }

  @Override public DailySales daily(UUID t, UUID outlet, String date) {
    var c = clockOf(t, outlet); var d = day(c, date); var s = repo.summary(t, outlet, d, d);
    var sales = new Sales(money(s.subtotal()), money(s.discounts()), money(s.serviceCharge()), money(s.tax()), money(s.roundOff()), money(s.grandTotal()));
    var collected = repo.byMethod(t, outlet, d, d);
    BigDecimal got = collected.stream().map(m -> new BigDecimal(m.amount())).reduce(BigDecimal.ZERO, BigDecimal::add);
    return new DailySales(d.toString(), outlet.toString(), s.orders(), repo.cancelledOrders(t, outlet, d, d),
        new Bills(s.bills(), s.paid(), s.bills() - s.paid(), s.voided(), money(s.voidedAmount())), sales, money(got), money(s.grandTotal().subtract(s.amountPaid())),
        collected, repo.byType(t, outlet, d, d), repo.items(t, outlet, d, d, 10), repo.extras(t, outlet, d, d));
  }
  @Override public List<ItemSale> items(UUID t, UUID outlet, String from, String to) { var r = range(clockOf(t, outlet), from, to); return repo.items(t, outlet, r[0], r[1], 1000); }
  @Override public List<MethodAmount> paymentModes(UUID t, UUID outlet, String from, String to) { var r = range(clockOf(t, outlet), from, to); return repo.byMethod(t, outlet, r[0], r[1]); }
  @Override public List<DiscountRow> discounts(UUID t, UUID outlet, String from, String to) { var r = range(clockOf(t, outlet), from, to); return repo.discounts(t, outlet, r[0], r[1]); }
  @Override public List<CashierPayment> cashierPayments(UUID t, UUID outlet, String from, String to) { var r = range(clockOf(t, outlet), from, to); return repo.byCashier(t, outlet, r[0], r[1]); }
  @Override public List<OrderRow> orders(UUID t, UUID outlet, String from, String to, String status, String type) {
    if (status != null && !status.isBlank() && !java.util.Set.of("OPEN", "BILLED", "PAID", "CANCELLED").contains(status)) throw bad("BAD_STATUS", "Unknown order status");
    if (type != null && !type.isBlank() && !java.util.Set.of("DINE_IN", "TAKEAWAY", "DELIVERY").contains(type)) throw bad("BAD_TYPE", "Unknown order type");
    var r = range(clockOf(t, outlet), from, to);
    return repo.orders(t, outlet, r[0], r[1], status == null || status.isBlank() ? null : status, type == null || type.isBlank() ? null : type, 500);
  }
  @Override public List<VoidRow> voids(UUID t, UUID outlet, String from, String to) { var r = range(clockOf(t, outlet), from, to); return repo.voids(t, outlet, r[0], r[1]); }
  @Override public List<HourRow> hourly(UUID t, UUID outlet, String date) { var c = clockOf(t, outlet); return repo.hourly(t, outlet, day(c, date), c.timezone()); }

  @Override public String csv(UUID t, UUID outlet, String report, String from, String to, String date) {
    List<List<String>> rows = new ArrayList<>();
    switch (report) {
      case "item-sales" -> { rows.add(List.of("Item", "Quantity", "Amount")); items(t, outlet, from, to).forEach(x -> rows.add(List.of(text(x.name()), x.quantity(), x.amount()))); }
      case "payment-modes" -> { rows.add(List.of("Method", "Amount")); paymentModes(t, outlet, from, to).forEach(x -> rows.add(List.of(x.method(), x.amount()))); }
      case "cashier-payments" -> { rows.add(List.of("Cashier", "Method", "Payments", "Amount")); cashierPayments(t, outlet, from, to).forEach(x -> rows.add(List.of(text(x.cashier()), x.method(), String.valueOf(x.payments()), x.amount()))); }
      case "discounts" -> { rows.add(List.of("Date", "Bill", "Type", "Value", "Discount", "Reason")); discounts(t, outlet, from, to).forEach(x -> rows.add(List.of(x.date(), text(x.billNumber()), nz(x.type()), nz(x.value()), x.amount(), text(x.reason())))); }
      case "voids" -> { rows.add(List.of("Date", "Bill", "Amount", "Reason", "Voided at")); voids(t, outlet, from, to).forEach(x -> rows.add(List.of(x.date(), text(x.billNumber()), x.amount(), text(x.reason()), nz(x.voidedAt())))); }
      case "hourly" -> { rows.add(List.of("Hour", "Bills", "Amount")); hourly(t, outlet, date).forEach(x -> rows.add(List.of(String.valueOf(x.hour()), String.valueOf(x.bills()), x.amount()))); }
      case "daily-sales" -> {
        var d = daily(t, outlet, date);
        rows.add(List.of("Date", "Orders", "Bills", "Voided bills", "Subtotal", "Discounts", "Service charge", "Tax", "Round off", "Grand total", "Collected", "Outstanding"));
        rows.add(List.of(d.date(), String.valueOf(d.orders()), String.valueOf(d.bills().count()), String.valueOf(d.bills().voidedCount()), d.sales().subtotal(), d.sales().discounts(), d.sales().serviceCharge(), d.sales().tax(), d.sales().roundOff(), d.sales().grandTotal(), d.collected(), d.outstanding()));
      }
      default -> throw ApiException.notFound("Report");
    }
    StringBuilder sb = new StringBuilder("﻿");   // byte-order mark so Excel reads the rupee amounts and names as UTF-8
    for (var row : rows) { for (int i = 0; i < row.size(); i++) { if (i > 0) sb.append(','); sb.append(cell(row.get(i))); } sb.append("\r\n"); }
    return sb.toString();
  }
  private static String nz(String s) { return s == null ? "" : s; }
  /** Free text that starts with = + - @ would be run as a formula by a spreadsheet: a leading apostrophe makes it plain text. */
  private static String text(String s) { String v = nz(s); return !v.isEmpty() && "=+-@\t\r".indexOf(v.charAt(0)) >= 0 ? "'" + v : v; }
  private static String cell(String v) { return v.contains(",") || v.contains("\"") || v.contains("\n") || v.contains("\r") ? "\"" + v.replace("\"", "\"\"") + "\"" : v; }
}
