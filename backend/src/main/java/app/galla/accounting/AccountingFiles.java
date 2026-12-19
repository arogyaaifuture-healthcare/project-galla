package app.galla.accounting;

import app.galla.accounting.AccountingDtos.*;
import app.galla.accounting.AccountingRepository.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** Builds the downloadable files (CSV for spreadsheets, XML for Tally). Pure text work, no database. */
final class AccountingFiles {
  private AccountingFiles() {}
  private static final DateTimeFormatter TALLY_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
  static final Map<String, String> DEFAULT_LEDGERS = Map.ofEntries(Map.entry("cash", "Cash"), Map.entry("card", "Card receipts"), Map.entry("upi", "UPI receipts"), Map.entry("other", "Other receipts"),
      Map.entry("onAccount", "Customer credit"), Map.entry("loyalty", "Loyalty redemption"), Map.entry("unpaid", "Unpaid bills"), Map.entry("salesTemplate", "Sales {rate}%"), Map.entry("cgst", "CGST"),
      Map.entry("sgst", "SGST"), Map.entry("igst", "IGST"), Map.entry("otherTax", "Other tax"), Map.entry("roundOff", "Round off"), Map.entry("salesReturn", "Sales returns"), Map.entry("returnTax", "GST on sales returns"));

  /** A text cell: quoted when needed, and a leading = + - @ is defused so a spreadsheet never runs it as a formula. */
  static String cell(String v) {
    var s = v == null ? "" : v.replaceAll("[\\r\\n\\t]+", " ").trim();
    if (!s.isEmpty() && "=+-@".indexOf(s.charAt(0)) >= 0) s = "'" + s;
    return s.contains(",") || s.contains("\"") ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
  }
  private static String line(String... cells) { return String.join(",", cells) + "\r\n"; }
  private static String num(String v) { return v == null ? "" : v; }

  static String registerCsv(List<RegisterRow> rows) {
    var sb = new StringBuilder("\uFEFF").append(line("Date", "Bill number", "Status", "Customer", "Buyer GSTIN", "Taxable value", "Discount", "Service charge", "CGST", "SGST", "IGST", "Other tax", "Total tax", "Round off", "Bill total", "Paid by"));
    for (var r : rows) sb.append(line(r.date(), cell(r.billNumber()), r.status(), cell(r.customer()), cell(r.buyerGstin()), num(r.taxable()), num(r.discount()), num(r.serviceCharge()), num(r.cgst()), num(r.sgst()), num(r.igst()), num(r.otherTax()), num(r.tax()), num(r.roundOff()), num(r.total()), cell(r.paidBy())));
    return sb.toString();
  }
  static String gstCsv(GstSummary g) {
    var sb = new StringBuilder("\uFEFF");
    sb.append(line("GST working paper - check with your accountant before filing")).append(line("Period", g.from() + " to " + g.to(), "GSTIN", cell(g.gstin()))).append("\r\n");
    sb.append(line("B2C sales by tax rate")).append(line("Rate %", "Taxable value", "CGST", "SGST", "IGST", "Other tax", "Total tax"));
    for (var r : g.b2cByRate()) sb.append(line(r.ratePercent(), r.taxable(), r.cgst(), r.sgst(), r.igst(), r.otherTax(), r.tax()));
    sb.append("\r\n").append(line("B2B invoices (buyer has a GSTIN)")).append(line("Date", "Invoice", "Buyer GSTIN", "Buyer", "Place of supply", "Taxable value", "Tax", "Invoice total"));
    for (var r : g.b2b()) sb.append(line(r.date(), cell(r.billNumber()), cell(r.buyerGstin()), cell(r.buyerName()), cell(r.placeOfSupply()), r.taxable(), r.tax(), r.total()));
    sb.append("\r\n").append(line("HSN / SAC summary")).append(line("HSN / SAC", "Rate %", "Quantity", "Taxable value", "Tax"));
    for (var r : g.hsn()) sb.append(line(cell(r.hsn().isEmpty() ? "(not set)" : r.hsn()), r.ratePercent(), r.quantity(), r.taxable(), r.tax()));
    var c = g.creditNotes();
    sb.append("\r\n").append(line("Credit notes (reduce what you owe)")).append(line("Count", "Taxable value", "Tax", "Total")).append(line(String.valueOf(c.count()), c.taxable(), c.tax(), c.total()));
    sb.append("\r\n").append(line("Total taxable value (before credit notes)", g.totalTaxable())).append(line("Total tax (before credit notes)", g.totalTax()));
    return sb.toString();
  }
  static String creditNotesCsv(List<CreditNoteRow> rows) {
    var sb = new StringBuilder("\uFEFF").append(line("Date", "Credit note", "Bill", "Reason", "Refunded by", "Taxable value", "Tax", "Total"));
    for (var r : rows) sb.append(line(r.date(), cell(r.number()), cell(r.billNumber()), cell(r.reason()), r.refundMethod(), r.taxable(), r.tax(), r.total()));
    return sb.toString();
  }
  static String settlementCsv(Settlement s) {
    var sb = new StringBuilder("\uFEFF").append(line("Method", "Payments", "Collected", "Tips (not sales)", "Refunded", "Net"));
    for (var r : s.methods()) sb.append(line(r.method(), String.valueOf(r.payments()), r.collected(), r.tips(), r.refunded(), r.net()));
    sb.append(line("Total", "", s.totalCollected(), s.totalTips(), s.totalRefunded(), ""));
    return sb.toString();
  }

  // ---- Tally -------------------------------------------------------------------------------------------------------------------------------------------------------------------

  private record Entry(String ledger, BigDecimal amount, boolean debit) {}
  static String xml(String v) {
    var sb = new StringBuilder();
    for (char c : (v == null ? "" : v).toCharArray()) {
      switch (c) {
        case '&' -> sb.append("&amp;"); case '<' -> sb.append("&lt;"); case '>' -> sb.append("&gt;"); case '"' -> sb.append("&quot;"); case '\'' -> sb.append("&apos;");
        default -> { if (c >= 0x20 || c == '\t') sb.append(c); }
      }
    }
    return sb.toString();
  }
  private static BigDecimal two(BigDecimal v) { return v.setScale(2, RoundingMode.HALF_UP); }
  private static String ledger(Map<String, String> l, String key) { var v = l.get(key); return v == null || v.isBlank() ? DEFAULT_LEDGERS.get(key) : v; }
  private static String tender(Map<String, String> l, String method) {
    return ledger(l, switch (method) { case "CASH" -> "cash"; case "CARD" -> "card"; case "UPI" -> "upi"; case "ON_ACCOUNT" -> "onAccount"; case "LOYALTY" -> "loyalty"; default -> "other"; });
  }
  private static String rate(BigDecimal r) { return r.stripTrailingZeros().toPlainString(); }
  /** Adds an entry on the debit or credit side. A negative amount switches sides, so the voucher always balances. */
  private static void add(List<Entry> out, String ledger, BigDecimal amount, boolean debit) {
    var a = two(amount); if (a.signum() == 0) return;
    out.add(a.signum() > 0 ? new Entry(ledger, a, debit) : new Entry(ledger, a.negate(), !debit));
  }
  private static void voucher(StringBuilder sb, String type, String number, LocalDate date, String narration, List<Entry> entries) {
    if (entries.isEmpty()) return;
    sb.append("<TALLYMESSAGE xmlns:UDF=\"TallyUDF\"><VOUCHER VCHTYPE=\"").append(xml(type)).append("\" ACTION=\"Create\" OBJVIEW=\"Accounting Voucher View\">")
        .append("<DATE>").append(TALLY_DATE.format(date)).append("</DATE><VOUCHERTYPENAME>").append(xml(type)).append("</VOUCHERTYPENAME><VOUCHERNUMBER>").append(xml(number)).append("</VOUCHERNUMBER>")
        .append("<NARRATION>").append(xml(narration)).append("</NARRATION>");
    for (var e : entries) if (e.debit()) { sb.append("<PARTYLEDGERNAME>").append(xml(e.ledger())).append("</PARTYLEDGERNAME>"); break; }
    for (var e : entries) sb.append("<ALLLEDGERENTRIES.LIST><LEDGERNAME>").append(xml(e.ledger())).append("</LEDGERNAME><ISDEEMEDPOSITIVE>").append(e.debit() ? "Yes" : "No").append("</ISDEEMEDPOSITIVE><AMOUNT>")
        .append(e.debit() ? e.amount().negate().toPlainString() : e.amount().toPlainString()).append("</AMOUNT></ALLLEDGERENTRIES.LIST>");
    sb.append("</VOUCHER></TALLYMESSAGE>");
  }

  /** One Sales voucher per business day and one Credit Note voucher per day with returns. Every voucher balances to the paisa. */
  static String tallyXml(String company, String outletCode, Map<String, String> ledgers, List<DayRate> rates, List<DayTender> tenders, List<DayBills> bills, List<DayReturn> returns) {
    var sb = new StringBuilder("<ENVELOPE><HEADER><TALLYREQUEST>Import Data</TALLYREQUEST></HEADER><BODY><IMPORTDATA><REQUESTDESC><REPORTNAME>Vouchers</REPORTNAME><STATICVARIABLES>");
    if (company != null && !company.isBlank()) sb.append("<SVCURRENTCOMPANY>").append(xml(company)).append("</SVCURRENTCOMPANY>");
    sb.append("</STATICVARIABLES></REQUESTDESC><REQUESTDATA>");
    var days = new TreeSet<LocalDate>(); bills.forEach((b) -> days.add(b.date())); returns.forEach((r) -> days.add(r.date()));
    for (var d : days) {
      var day = bills.stream().filter((b) -> b.date().equals(d)).findFirst();
      if (day.isPresent()) {
        var entries = new ArrayList<Entry>(); var credit = BigDecimal.ZERO; var paid = BigDecimal.ZERO;
        BigDecimal cg = BigDecimal.ZERO, sg = BigDecimal.ZERO, ig = BigDecimal.ZERO, ot = BigDecimal.ZERO;
        for (var r : rates) if (r.date().equals(d)) {
          add(entries, ledger(ledgers, "salesTemplate").replace("{rate}", rate(r.rate())), r.taxable(), false);
          credit = credit.add(two(r.taxable())); cg = cg.add(r.cgst()); sg = sg.add(r.sgst()); ig = ig.add(r.igst()); ot = ot.add(r.other());
        }
        add(entries, ledger(ledgers, "cgst"), cg, false); add(entries, ledger(ledgers, "sgst"), sg, false); add(entries, ledger(ledgers, "igst"), ig, false); add(entries, ledger(ledgers, "otherTax"), ot, false);
        credit = credit.add(two(cg)).add(two(sg)).add(two(ig)).add(two(ot));
        var grand = two(day.get().grandTotal());
        add(entries, ledger(ledgers, "roundOff"), grand.subtract(credit), false);                      // whatever rounding is left, so the sides agree
        for (var t : tenders) if (t.date().equals(d)) { add(entries, tender(ledgers, t.method()), t.amount(), true); paid = paid.add(two(t.amount())); }
        add(entries, ledger(ledgers, "unpaid"), grand.subtract(paid), true);
        voucher(sb, "Sales", "S-" + outletCode + "-" + TALLY_DATE.format(d), d, "Galla sales for " + d + " (" + day.get().bills() + " bills)", entries);
      }
      var rets = returns.stream().filter((r) -> r.date().equals(d)).toList();
      if (!rets.isEmpty()) {
        var entries = new ArrayList<Entry>(); BigDecimal taxable = BigDecimal.ZERO, tax = BigDecimal.ZERO, total = BigDecimal.ZERO;
        for (var r : rets) { taxable = taxable.add(two(r.taxable())); tax = tax.add(two(r.tax())); total = total.add(two(r.total())); add(entries, tender(ledgers, r.method()), r.total(), false); }
        add(entries, ledger(ledgers, "salesReturn"), taxable, true); add(entries, ledger(ledgers, "returnTax"), tax, true);
        add(entries, ledger(ledgers, "roundOff"), total.subtract(taxable).subtract(tax), true);
        voucher(sb, "Credit Note", "CN-" + outletCode + "-" + TALLY_DATE.format(d), d, "Galla credit notes for " + d, entries);
      }
    }
    return sb.append("</REQUESTDATA></IMPORTDATA></BODY></ENVELOPE>").toString();
  }
}
