package app.galla.insights;

import app.galla.common.ApiException;
import app.galla.insights.AiClient.ToolSpec;
import app.galla.reporting.ReportsDtos.DailySales;
import app.galla.reporting.ReportsService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * The fixed catalogue of reports the assistant may run. Each is an existing, tenant-scoped report; arguments are checked here and again by the report.
 * There is no way to run anything else: no SQL, no writes, and no customer names, phones or emails.
 */
@Component
class InsightTools {
  static final int MAX_DAYS = 45, MAX_ROWS = 50;
  private final ReportsService reports;
  InsightTools(ReportsService reports) { this.reports = reports; }

  record Tool(String name, String title, String description, Map<String, Object> schema) {}

  private static Map<String, Object> schema(String... props) {
    var p = new LinkedHashMap<String, Object>(); var required = new ArrayList<String>();
    for (var n : props) {
      p.put(n, switch (n) {
        case "limit" -> Map.of("type", "integer", "description", "How many rows, 1 to 20");
        case "date" -> Map.of("type", "string", "description", "A business date, YYYY-MM-DD");
        case "from" -> Map.of("type", "string", "description", "First date, YYYY-MM-DD");
        default -> Map.of("type", "string", "description", "Last date, YYYY-MM-DD, not before from");
      });
      if (!n.equals("limit")) required.add(n);
    }
    return Map.of("type", "object", "properties", p, "required", required);
  }
  private static final List<Tool> CATALOGUE = List.of(
      new Tool("daily_summary", "Day summary", "Sales, bills, discounts, tax, collected money, payment methods, order types and top 5 items for one day.", schema("date")),
      new Tool("sales_summary", "Sales by day", "Sales, bills, discounts and voids for each day in a range of at most " + MAX_DAYS + " days, with a TOTAL row.", schema("from", "to")),
      new Tool("top_items", "Top items", "Best selling items by amount in a range, with quantity.", schema("from", "to", "limit")),
      new Tool("payment_modes", "Payment methods", "Money collected by payment method in a range.", schema("from", "to")),
      new Tool("discounts", "Discounts", "Bills with a discount in a range, biggest first, with a TOTAL row.", schema("from", "to")),
      new Tool("voids", "Voided bills", "Bills that were voided in a range, biggest first, with a TOTAL row.", schema("from", "to")),
      new Tool("hourly_sales", "Sales by hour", "Bills and sales for each hour of one day.", schema("date")),
      new Tool("cashier_payments", "Money taken by each cashier", "Payments recorded by each staff member, by payment method, in a range.", schema("from", "to")));

  List<Tool> catalogue() { return CATALOGUE; }
  List<ToolSpec> specs() { return CATALOGUE.stream().map(t -> new ToolSpec(t.name(), t.description(), t.schema())).toList(); }
  Tool tool(String name) { return CATALOGUE.stream().filter(t -> t.name().equals(name)).findFirst().orElse(null); }
  /** The outlet's current business date. Also proves the outlet belongs to the restaurant. */
  LocalDate today(UUID t, UUID o) { return LocalDate.parse(reports.daily(t, o, null).date()); }

  private static ApiException bad(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }
  private static String text(Map<String, Object> a, String k) { var v = a == null ? null : a.get(k); return v == null ? "" : String.valueOf(v).trim(); }
  private static LocalDate date(Map<String, Object> a, String k) {
    try { return LocalDate.parse(text(a, k)); } catch (DateTimeParseException e) { throw bad("BAD_DATE", k + " must be a date like 2026-12-31"); }
  }
  private static LocalDate[] range(Map<String, Object> a) {
    var f = date(a, "from"); var e = date(a, "to");
    if (e.isBefore(f)) throw bad("BAD_RANGE", "to is before from");
    if (ChronoUnit.DAYS.between(f, e) + 1 > MAX_DAYS) throw bad("RANGE_TOO_LONG", "Ask for at most " + MAX_DAYS + " days at a time");
    return new LocalDate[] {f, e};
  }
  private static BigDecimal d(String s) { return s == null || s.isBlank() ? BigDecimal.ZERO : new BigDecimal(s); }
  private static String m(BigDecimal v) { return v.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString(); }
  private static Map<String, Object> row(Object... kv) { var r = new LinkedHashMap<String, Object>(); for (int i = 0; i < kv.length; i += 2) r.put((String) kv[i], kv[i + 1]); return r; }
  private static String clip(String s) { var x = s == null ? "" : s.replaceAll("\\s+", " ").trim(); return x.length() > 60 ? x.substring(0, 60) : x; }

  /** Runs one tool for this restaurant. Throws ApiException (422 or 404) for bad arguments. */
  List<Map<String, Object>> run(UUID t, UUID o, String name, Map<String, Object> a) {
    LocalDate[] r;
    switch (name) {
      case "daily_summary": return dailyRows(reports.daily(t, o, date(a, "date").toString()));
      case "sales_summary": {
        r = range(a); var rows = new ArrayList<Map<String, Object>>();
        int bills = 0, paid = 0, voided = 0; var sales = BigDecimal.ZERO; var disc = BigDecimal.ZERO; var got = BigDecimal.ZERO;
        for (var day = r[0]; !day.isAfter(r[1]); day = day.plusDays(1)) {
          DailySales s = reports.daily(t, o, day.toString());
          rows.add(row("date", s.date(), "bills", String.valueOf(s.bills().count()), "sales", s.sales().grandTotal(), "discounts", s.sales().discounts(), "voidedBills", String.valueOf(s.bills().voidedCount()), "collected", s.collected()));
          bills += s.bills().count(); paid += s.bills().paidCount(); voided += s.bills().voidedCount(); sales = sales.add(d(s.sales().grandTotal())); disc = disc.add(d(s.sales().discounts())); got = got.add(d(s.collected()));
        }
        rows.add(row("date", "TOTAL", "bills", String.valueOf(bills), "sales", m(sales), "discounts", m(disc), "voidedBills", String.valueOf(voided), "collected", m(got)));
        return rows;
      }
      case "top_items": {
        r = range(a); int limit = 10; try { limit = Math.max(1, Math.min(20, Integer.parseInt(text(a, "limit")))); } catch (NumberFormatException ignored) { /* default */ }
        return reports.items(t, o, r[0].toString(), r[1].toString()).stream().limit(limit).map(i -> row("item", clip(i.name()), "quantity", i.quantity(), "amount", i.amount())).toList();
      }
      case "payment_modes": { r = range(a); return reports.paymentModes(t, o, r[0].toString(), r[1].toString()).stream().map(x -> row("method", x.method(), "amount", x.amount())).toList(); }
      case "discounts": {
        r = range(a); var all = reports.discounts(t, o, r[0].toString(), r[1].toString()); var sorted = all.stream().sorted(Comparator.comparing((app.galla.reporting.ReportsDtos.DiscountRow x) -> d(x.amount())).reversed()).toList();
        var rows = new ArrayList<Map<String, Object>>(sorted.stream().limit(MAX_ROWS).map(x -> row("date", x.date(), "bill", x.billNumber(), "type", x.type(), "amount", x.amount(), "reason", clip(x.reason()))).toList());
        rows.add(row("date", "TOTAL", "bill", all.size() + " bills" + (all.size() > MAX_ROWS ? " (biggest " + MAX_ROWS + " shown)" : ""), "type", "", "amount", m(all.stream().map(x -> d(x.amount())).reduce(BigDecimal.ZERO, BigDecimal::add)), "reason", ""));
        return rows;
      }
      case "voids": {
        r = range(a); var all = reports.voids(t, o, r[0].toString(), r[1].toString()); var sorted = all.stream().sorted(Comparator.comparing((app.galla.reporting.ReportsDtos.VoidRow x) -> d(x.amount())).reversed()).toList();
        var rows = new ArrayList<Map<String, Object>>(sorted.stream().limit(MAX_ROWS).map(x -> row("date", x.date(), "bill", x.billNumber(), "amount", x.amount(), "reason", clip(x.reason()))).toList());
        rows.add(row("date", "TOTAL", "bill", all.size() + " bills" + (all.size() > MAX_ROWS ? " (biggest " + MAX_ROWS + " shown)" : ""), "amount", m(all.stream().map(x -> d(x.amount())).reduce(BigDecimal.ZERO, BigDecimal::add)), "reason", ""));
        return rows;
      }
      case "hourly_sales": return reports.hourly(t, o, date(a, "date").toString()).stream().map(h -> row("hour", h.hour() + ":00", "bills", String.valueOf(h.bills()), "amount", h.amount())).toList();
      case "cashier_payments": { r = range(a); return reports.cashierPayments(t, o, r[0].toString(), r[1].toString()).stream().map(c -> row("cashier", clip(c.cashier()), "method", c.method(), "payments", String.valueOf(c.payments()), "amount", c.amount())).toList(); }
      default: throw new IllegalArgumentException("Unknown tool");
    }
  }

  private static List<Map<String, Object>> dailyRows(DailySales s) {
    var rows = new ArrayList<Map<String, Object>>();
    rows.add(row("what", "Date", "value", s.date())); rows.add(row("what", "Bills", "value", String.valueOf(s.bills().count())));
    rows.add(row("what", "Paid bills", "value", String.valueOf(s.bills().paidCount()))); rows.add(row("what", "Unpaid bills", "value", String.valueOf(s.bills().unpaidCount())));
    rows.add(row("what", "Voided bills", "value", s.bills().voidedCount() + " worth " + s.bills().voidedAmount()));
    rows.add(row("what", "Sales before tax and discount", "value", s.sales().subtotal())); rows.add(row("what", "Discounts", "value", s.sales().discounts()));
    rows.add(row("what", "Tax", "value", s.sales().tax())); rows.add(row("what", "Sales total", "value", s.sales().grandTotal()));
    rows.add(row("what", "Collected", "value", s.collected())); rows.add(row("what", "Still to collect", "value", s.outstanding()));
    s.byPaymentMethod().forEach(x -> rows.add(row("what", "Paid by " + x.method(), "value", x.amount())));
    s.byOrderType().forEach(x -> rows.add(row("what", x.type() + " (" + x.bills() + " bills)", "value", x.amount())));
    s.topItems().stream().limit(5).forEach(x -> rows.add(row("what", "Item: " + clip(x.name()) + " x" + x.quantity(), "value", x.amount())));
    return rows;
  }
}
