package app.galla.books;

import app.galla.accounting.AccountingDtos.CreditNoteRow;
import app.galla.accounting.AccountingDtos.GstSummary;
import app.galla.accounting.AccountingDtos.RegisterRow;
import app.galla.books.BooksDtos.GstPosition;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * The filing pack for the accountant: one ZIP of CSV working sheets laid out by GSTR-1 table, a GSTR-3B working and the books. It is
 * a set of working papers, not a return, and its column layout has not been checked against the GST portal's current offline tool.
 * Pure formatting; every figure comes from the reports the app already shows.
 */
final class CaPack {
  private static final BigDecimal ZERO = BigDecimal.ZERO;
  private CaPack() {}

  /** What goes in: the already-built reports and the two stored CSVs. */
  record Input(LocalDate from, LocalDate to, String outletName, GstSummary gst, List<RegisterRow> register, List<CreditNoteRow> creditNotes, GstPosition position,
               String salesRegisterCsv, String expensesCsv, String dayBookCsv, String tallyExpensesXml) {}

  static byte[] build(Input in) {
    var files = new LinkedHashMap<String, String>();
    files.put("00_READ_ME_FIRST.txt", readme(in));
    files.put("01_GSTR1_table4A_B2B_invoices.csv", b2b(in.gst()));
    files.put("02_GSTR1_table7_B2C_by_rate.csv", b2c(in.gst()));
    files.put("03_GSTR1_table9B_credit_notes.csv", notes(in.creditNotes()));
    files.put("04_GSTR1_table12_HSN_summary.csv", hsn(in.gst()));
    files.put("05_GSTR1_table13_documents_issued.csv", documents(in.register()));
    files.put("06_GSTR3B_working.csv", gstr3b(in));
    files.put("07_sales_register.csv", in.salesRegisterCsv());
    files.put("08_expenses.csv", in.expensesCsv());
    files.put("09_day_book.csv", in.dayBookCsv());
    files.put("10_tally_expense_vouchers.xml", in.tallyExpensesXml());
    var out = new ByteArrayOutputStream();
    try (var zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
      for (var e : files.entrySet()) {
        zip.putNextEntry(new ZipEntry(e.getKey()));
        var text = e.getValue();
        zip.write((text.startsWith("\uFEFF") || e.getKey().endsWith(".txt") || e.getKey().endsWith(".xml") ? text : "\uFEFF" + text).getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
      }
    } catch (IOException e) { throw new UncheckedIOException(e); }
    return out.toByteArray();
  }

  static String cell(String v) {
    var x = v == null ? "" : v;
    if (!x.isEmpty() && "=+-@\t\r".indexOf(x.charAt(0)) >= 0 && !x.matches("-?\\d+(\\.\\d+)?")) x = "'" + x;
    return x.contains(",") || x.contains("\"") || x.contains("\n") ? "\"" + x.replace("\"", "\"\"") + "\"" : x;
  }
  private static String line(String... c) { var b = new StringBuilder(); for (int i = 0; i < c.length; i++) b.append(i == 0 ? "" : ",").append(cell(c[i])); return b.append("\r\n").toString(); }
  private static BigDecimal n(String s) { return s == null || s.isBlank() ? ZERO : new BigDecimal(s); }
  private static String s(BigDecimal v) { return v.setScale(2, RoundingMode.HALF_UP).toPlainString(); }

  private static String readme(Input in) {
    return String.join("\r\n",
        "GALLA GST FILING PACK",
        "Outlet: " + in.outletName() + "    GSTIN: " + (in.gst().gstin() == null || in.gst().gstin().isBlank() ? "(not set in Galla)" : in.gst().gstin()),
        "Period: " + in.from() + " to " + in.to() + " (by business date)",
        "",
        "WHAT THIS IS",
        "Working sheets for your CA, laid out by GSTR-1 table, plus a GSTR-3B working and the books. Every figure comes from the bills, credit notes",
        "and expenses entered in Galla. It is not a return and nothing here has been filed or sent to the GST portal.",
        "",
        "FILES",
        "01  Table 4A   Sales to buyers who gave a GSTIN, invoice by invoice.",
        "02  Table 7    Sales to everyone else, added up by tax rate (CGST, SGST, IGST).",
        "03  Table 9B   Credit notes (sales returns and refunds). Galla does not split them into registered and unregistered; your CA assigns them.",
        "04  Table 12   HSN / SAC summary. Dishes without an HSN or SAC code show as (not set): fix them in the menu before filing.",
        "05  Table 13   Bill number ranges issued, with how many were cancelled.",
        "06  GSTR-3B    Outward tax, credit notes, input tax typed into Galla, and the net payable.",
        "07-09          Sales register, expenses and day book for tying out to the books.",
        "10             Tally Payment vouchers for the expenses (ledger names: the expense category, \"Input GST\" and \"Bank account\"; they must exist in Tally).",
        "",
        "PLEASE CHECK BEFORE FILING",
        "- The column order here follows the GSTR-1 table names. It has NOT been checked against the current GST portal offline tool or JSON format,",
        "  so your CA may need to key in or paste the figures.",
        "- Input tax credit counts only the GST typed in against purchases and expenses. If your outlet charges the 5% restaurant rate without credit,",
        "  your CA will decide what is claimable. Confirm rates and eligibility with your CA; Galla does not decide them.",
        "- Place of supply and inter-state sales depend on what was recorded on each bill.",
        "- Bills still open or not yet closed for the day are not complete; close the days first (Day close).",
        "- Rounding: figures are shown to the paisa; the portal rounds each invoice, so small differences are normal.",
        "",
        "Contact: support@galla.org.in, +91 92582 26632",
        "");
  }

  private static String b2b(GstSummary g) {
    var b = new StringBuilder(line("GSTIN/UIN of Recipient", "Receiver Name", "Invoice Number", "Invoice date", "Invoice Value", "Place Of Supply", "Taxable Value", "Total Tax"));
    for (var r : g.b2b()) b.append(line(r.buyerGstin(), r.buyerName(), r.billNumber(), r.date(), r.total(), r.placeOfSupply(), r.taxable(), r.tax()));
    return b.toString();
  }
  private static String b2c(GstSummary g) {
    var b = new StringBuilder(line("Rate %", "Taxable Value", "Central Tax", "State/UT Tax", "Integrated Tax", "Cess or other", "Total Tax"));
    for (var r : g.b2cByRate()) b.append(line(r.ratePercent(), r.taxable(), r.cgst(), r.sgst(), r.igst(), r.otherTax(), r.tax()));
    return b.toString();
  }
  private static String notes(List<CreditNoteRow> l) {
    var b = new StringBuilder(line("Note Number", "Note date", "Against invoice", "Reason", "Refund method", "Taxable Value", "Tax", "Note Value"));
    for (var r : l) b.append(line(r.number(), r.date(), r.billNumber(), r.reason(), r.refundMethod(), r.taxable(), r.tax(), r.total()));
    return b.toString();
  }
  private static String hsn(GstSummary g) {
    var b = new StringBuilder(line("HSN/SAC", "Rate %", "Total Quantity", "Taxable Value", "Total Tax"));
    for (var r : g.hsn()) b.append(line(r.hsn() == null || r.hsn().isEmpty() ? "(not set)" : r.hsn(), r.ratePercent(), r.quantity(), r.taxable(), r.tax()));
    return b.toString();
  }

  /** First and last bill number, how many were issued and how many cancelled. Bill numbers are zero-padded, so the text order is the numeric order. */
  static String documents(List<RegisterRow> reg) {
    var b = new StringBuilder(line("Nature of document", "Sr. No. From", "Sr. No. To", "Total Number", "Cancelled", "Net issued"));
    String first = null, last = null; int total = 0, cancelled = 0;
    for (var r : reg) {
      total++; if ("VOID".equals(r.status())) cancelled++;
      if (first == null || r.billNumber().compareTo(first) < 0) first = r.billNumber();
      if (last == null || r.billNumber().compareTo(last) > 0) last = r.billNumber();
    }
    if (total > 0) b.append(line("Invoices for outward supply", first, last, String.valueOf(total), String.valueOf(cancelled), String.valueOf(total - cancelled)));
    return b.toString();
  }

  private static String gstr3b(Input in) {
    var taxable = ZERO; var cgst = ZERO; var sgst = ZERO; var igst = ZERO; var other = ZERO;
    for (var r : in.register()) {
      if ("VOID".equals(r.status())) continue;
      taxable = taxable.add(n(r.taxable())); cgst = cgst.add(n(r.cgst())); sgst = sgst.add(n(r.sgst())); igst = igst.add(n(r.igst())); other = other.add(n(r.otherTax()));
    }
    var cnTaxable = ZERO; var cnTax = ZERO;
    for (var c : in.creditNotes()) { cnTaxable = cnTaxable.add(n(c.taxable())); cnTax = cnTax.add(n(c.tax())); }
    var p = in.position();
    var b = new StringBuilder(line("Section", "Description", "Taxable Value", "Integrated Tax", "Central Tax", "State/UT Tax", "Cess or other", "Total Tax"));
    b.append(line("3.1(a)", "Outward taxable supplies (bills, cancelled ones left out)", s(taxable), s(igst), s(cgst), s(sgst), s(other), s(igst.add(cgst).add(sgst).add(other))));
    b.append(line("3.1(a) less", "Credit notes in the period (tax heads not split)", s(cnTaxable.negate()), "", "", "", "", s(cnTax.negate())));
    b.append(line("4", "Input tax typed in against purchases (heads not split)", "", "", "", "", "", s(n(p.inputOnPurchases()))));
    b.append(line("4", "Input tax typed in against expenses (heads not split)", "", "", "", "", "", s(n(p.inputOnExpenses()))));
    b.append(line("", "Tax payable after credit notes and input tax (Galla's own sum)", "", "", "", "", "", p.netPayable()));
    b.append(line("", "A negative figure means input tax exceeds output tax. Eligibility of credit is for your CA to decide.", "", "", "", "", "", ""));
    return b.toString();
  }
}
