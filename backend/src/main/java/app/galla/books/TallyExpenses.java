package app.galla.books;

import app.galla.books.BooksRepository.Expense;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Tally Payment vouchers for the expenses typed into Galla, to import next to the sales file. One voucher per expense: the category ledger and
 * "Input GST" are debited and cash or the bank ledger is credited, so every voucher balances to the paisa. Cancelled expenses are never sent.
 * The ledger names must already exist in Tally; they are the category names, {@link #INPUT_GST} and {@link #BANK}.
 */
final class TallyExpenses {
  static final String INPUT_GST = "Input GST", BANK = "Bank account";
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
  private TallyExpenses() {}

  static String xml(String company, String outletCode, String cashLedger, List<Expense> expenses) {
    var sb = new StringBuilder("<ENVELOPE><HEADER><TALLYREQUEST>Import Data</TALLYREQUEST></HEADER><BODY><IMPORTDATA><REQUESTDESC><REPORTNAME>Vouchers</REPORTNAME><STATICVARIABLES>");
    if (company != null && !company.isBlank()) sb.append("<SVCURRENTCOMPANY>").append(esc(company)).append("</SVCURRENTCOMPANY>");
    sb.append("</STATICVARIABLES></REQUESTDESC><REQUESTDATA>");
    for (var e : expenses) {
      if (e.voided()) continue;
      var total = e.amount().setScale(2, RoundingMode.HALF_UP); var gst = e.gst().setScale(2, RoundingMode.HALF_UP);
      var net = total.subtract(gst);
      var from = "CASH".equals(e.paidVia()) ? cashLedger : BANK;
      var narration = e.category() + (e.vendor() == null || e.vendor().isBlank() ? "" : " - " + e.vendor()) + (e.billRef() == null || e.billRef().isBlank() ? "" : " (bill " + e.billRef() + ")")
          + (e.note() == null || e.note().isBlank() ? "" : " - " + e.note());
      sb.append("<TALLYMESSAGE xmlns:UDF=\"TallyUDF\"><VOUCHER VCHTYPE=\"Payment\" ACTION=\"Create\" OBJVIEW=\"Accounting Voucher View\"><DATE>").append(DATE.format(e.date()))
          .append("</DATE><VOUCHERTYPENAME>Payment</VOUCHERTYPENAME><VOUCHERNUMBER>EXP-").append(esc(outletCode)).append('-').append(DATE.format(e.date())).append('-').append(e.id().toString(), 0, 8)
          .append("</VOUCHERNUMBER><NARRATION>").append(esc(narration)).append("</NARRATION><PARTYLEDGERNAME>").append(esc(from)).append("</PARTYLEDGERNAME>");
      entry(sb, from, total, false);
      if (net.signum() > 0) entry(sb, e.category(), net, true);
      if (gst.signum() > 0) entry(sb, INPUT_GST, gst, true);
      sb.append("</VOUCHER></TALLYMESSAGE>");
    }
    return sb.append("</REQUESTDATA></IMPORTDATA></BODY></ENVELOPE>").toString();
  }

  /** Debit entries carry a negative amount in Tally's import format, credit entries a positive one. */
  private static void entry(StringBuilder sb, String ledger, BigDecimal amount, boolean debit) {
    sb.append("<ALLLEDGERENTRIES.LIST><LEDGERNAME>").append(esc(ledger)).append("</LEDGERNAME><ISDEEMEDPOSITIVE>").append(debit ? "Yes" : "No").append("</ISDEEMEDPOSITIVE><AMOUNT>")
        .append(debit ? amount.negate().toPlainString() : amount.toPlainString()).append("</AMOUNT></ALLLEDGERENTRIES.LIST>");
  }

  static String esc(String v) {
    var sb = new StringBuilder();
    for (char c : (v == null ? "" : v).toCharArray()) {
      switch (c) {
        case '&' -> sb.append("&amp;"); case '<' -> sb.append("&lt;"); case '>' -> sb.append("&gt;"); case '"' -> sb.append("&quot;"); case '\'' -> sb.append("&apos;");
        default -> { if (c >= 0x20) sb.append(c); }
      }
    }
    return sb.toString();
  }
}
