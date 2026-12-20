package app.galla.accounting;

import static org.junit.jupiter.api.Assertions.*;

import app.galla.accounting.AccountingRepository.*;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;

/** The text files an accountant opens: spreadsheet-safe CSV and balanced Tally vouchers. No database needed. */
class AccountingFilesTest {
  static BigDecimal d(String v) { return new BigDecimal(v); }
  static final LocalDate DAY = LocalDate.of(2026, 12, 19);

  @Test void csvDefusesFormulasAndQuotesCommas() {
    assertEquals("'=SUM(A1)", AccountingFiles.cell("=SUM(A1)"));
    assertEquals("'+91 98", AccountingFiles.cell("+91 98"));
    assertEquals("\"Asha, Rao\"", AccountingFiles.cell("Asha, Rao"));
    assertEquals("\"say \"\"hi\"\"\"", AccountingFiles.cell("say \"hi\""));
    assertEquals("a b", AccountingFiles.cell("a\nb"), "line breaks never split a row");
    assertEquals("", AccountingFiles.cell(null));
  }

  @Test void xmlEscapesAndDropsControlCharacters() {
    assertEquals("A &amp; B &lt;x&gt; &quot;q&quot; &apos;s&apos;", AccountingFiles.xml("A & B <x> \"q\" 's'"));
    assertEquals("ab", AccountingFiles.xml("a\u0001b"));
  }

  /** Sums every voucher's amounts: debits are negative, credits positive, so each voucher must come to exactly zero. */
  static void assertBalanced(String xml, int vouchers) throws Exception {
    var doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    var list = doc.getElementsByTagName("VOUCHER");
    assertEquals(vouchers, list.getLength());
    for (int i = 0; i < list.getLength(); i++) {
      var amounts = ((org.w3c.dom.Element) list.item(i)).getElementsByTagName("AMOUNT"); var total = BigDecimal.ZERO;
      for (int j = 0; j < amounts.getLength(); j++) total = total.add(new BigDecimal(amounts.item(j).getTextContent()));
      assertEquals(0, total.signum(), "voucher " + i + " does not balance: " + total);
    }
  }

  @Test void salesAndCreditNoteVouchersBalanceEvenWithUnpaidBillsAndRounding() throws Exception {
    var rates = List.of(new DayRate(DAY, d("5"), d("300.00"), d("7.50"), d("7.50"), BigDecimal.ZERO, BigDecimal.ZERO), new DayRate(DAY, d("18"), d("100.00"), d("9.00"), d("9.00"), BigDecimal.ZERO, BigDecimal.ZERO));
    var tenders = List.of(new DayTender(DAY, "CASH", d("105.00")), new DayTender(DAY, "UPI", d("200.00")), new DayTender(DAY, "ON_ACCOUNT", d("50.00")));
    var bills = List.of(new DayBills(DAY, 5, d("433.00")));                       // 400 + 33 tax = 433; tenders 355; 78 unpaid; no rounding left
    var returns = List.of(new DayReturn(DAY, "CASH", d("50.00"), d("2.50"), d("53.00")));   // 0.50 of rounding
    var xml = AccountingFiles.tallyXml("Spice & Co", "MAIN", AccountingFiles.DEFAULT_LEDGERS, rates, tenders, bills, returns);
    assertBalanced(xml, 2);
    assertTrue(xml.contains("<SVCURRENTCOMPANY>Spice &amp; Co</SVCURRENTCOMPANY>"));
    assertTrue(xml.contains("<LEDGERNAME>Sales 5%</LEDGERNAME>") && xml.contains("<LEDGERNAME>Sales 18%</LEDGERNAME>") && xml.contains("<LEDGERNAME>Unpaid bills</LEDGERNAME>"));
    assertTrue(xml.contains("<VOUCHERNUMBER>S-MAIN-20261219</VOUCHERNUMBER>") && xml.contains("<VOUCHERNUMBER>CN-MAIN-20261219</VOUCHERNUMBER>"));
    assertTrue(xml.contains("<DATE>20261219</DATE>"));
    assertTrue(xml.contains("<AMOUNT>-105.00</AMOUNT>"), "money received is a debit, written negative");
  }

  @Test void roundingLeftOverGoesToRoundOffOnTheRightSide() throws Exception {
    var rates = List.of(new DayRate(DAY, d("5"), d("100.00"), d("2.50"), d("2.50"), BigDecimal.ZERO, BigDecimal.ZERO));
    var bills = List.of(new DayBills(DAY, 1, d("105.00")));
    assertBalanced(AccountingFiles.tallyXml("", "M", AccountingFiles.DEFAULT_LEDGERS, rates, List.of(new DayTender(DAY, "CASH", d("105.00"))), bills, List.of()), 1);
    var up = AccountingFiles.tallyXml("", "M", AccountingFiles.DEFAULT_LEDGERS, rates, List.of(new DayTender(DAY, "CASH", d("105.00"))), List.of(new DayBills(DAY, 1, d("105.40"))), List.of());
    assertBalanced(up, 1); assertTrue(up.contains("<LEDGERNAME>Round off</LEDGERNAME>"));
    var down = AccountingFiles.tallyXml("", "M", AccountingFiles.DEFAULT_LEDGERS, rates, List.of(new DayTender(DAY, "CASH", d("104.60"))), List.of(new DayBills(DAY, 1, d("104.60"))), List.of());
    assertBalanced(down, 1);
  }

  @Test void customLedgerNamesAreUsedAndEmptyDaysProduceNoVoucher() throws Exception {
    var ledgers = new java.util.HashMap<>(AccountingFiles.DEFAULT_LEDGERS); ledgers.put("cash", "Cash in hand"); ledgers.put("salesTemplate", "Restaurant sales @ {rate} pct");
    var rates = List.of(new DayRate(DAY, d("5.00"), d("100.00"), d("2.50"), d("2.50"), BigDecimal.ZERO, BigDecimal.ZERO));
    var xml = AccountingFiles.tallyXml("", "M", Map.copyOf(ledgers), rates, List.of(new DayTender(DAY, "CASH", d("105.00"))), List.of(new DayBills(DAY, 1, d("105.00"))), List.of());
    assertTrue(xml.contains("<LEDGERNAME>Cash in hand</LEDGERNAME>") && xml.contains("<LEDGERNAME>Restaurant sales @ 5 pct</LEDGERNAME>"));
    assertEquals(0, AccountingFiles.tallyXml("", "M", AccountingFiles.DEFAULT_LEDGERS, List.of(), List.of(), List.of(), List.of()).split("<VOUCHER ", -1).length - 1);
  }
}
