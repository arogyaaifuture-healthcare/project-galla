package app.galla.books;

import static org.junit.jupiter.api.Assertions.*;

import app.galla.books.BooksRepository.Expense;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TallyExpensesTest {
  private static Expense ex(String cat, String amount, String gst, String via, boolean voided) {
    return new Expense(UUID.fromString("12345678-1234-1234-1234-123456789012"), LocalDate.of(2026, 12, 5), cat, "A & B", new BigDecimal(amount), new BigDecimal(gst), via, null, "INV-1", voided, null);
  }

  @Test void bankPaymentWithGstSplitsIntoThreeBalancedEntries() {
    var x = TallyExpenses.xml("Demo Co", "MAIN", "Cash", List.of(ex("Gas", "118.00", "18.00", "UPI", false)));
    assertTrue(x.contains("<DATE>20261205</DATE>"));
    assertTrue(x.contains("<VOUCHERNUMBER>EXP-MAIN-20261205-12345678</VOUCHERNUMBER>"));
    assertTrue(x.contains("<LEDGERNAME>Bank account</LEDGERNAME><ISDEEMEDPOSITIVE>No</ISDEEMEDPOSITIVE><AMOUNT>118.00</AMOUNT>"));
    assertTrue(x.contains("<AMOUNT>-100.00</AMOUNT>") && x.contains("<AMOUNT>-18.00</AMOUNT>"));
    assertTrue(x.contains("Gas - A &amp; B (bill INV-1)"), "text is escaped");
    assertTrue(x.contains("<SVCURRENTCOMPANY>Demo Co</SVCURRENTCOMPANY>"));
  }
  @Test void cashUsesTheCashLedgerAndNoGstLineWhenThereIsNone() {
    var x = TallyExpenses.xml("", "M", "Cash in hand", List.of(ex("Tea", "50.00", "0.00", "CASH", false)));
    assertTrue(x.contains("<LEDGERNAME>Cash in hand</LEDGERNAME>"));
    assertFalse(x.contains("Input GST"));
    assertFalse(x.contains("SVCURRENTCOMPANY"));
  }
  @Test void cancelledExpensesAreLeftOut() {
    assertFalse(TallyExpenses.xml("", "M", "Cash", List.of(ex("Gas", "10.00", "0.00", "CASH", true))).contains("VOUCHER "));
  }
}
