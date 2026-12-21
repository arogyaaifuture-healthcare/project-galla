package app.galla.books;

import static org.junit.jupiter.api.Assertions.*;

import app.galla.accounting.AccountingDtos.RegisterRow;
import java.util.List;
import org.junit.jupiter.api.Test;

class CaPackTest {
  private static RegisterRow bill(String no, String status) {
    return new RegisterRow("2026-12-01", no, status, "", "", "100.00", "0.00", "0.00", "2.50", "2.50", "0.00", "0.00", "5.00", "0.00", "105.00", "CASH");
  }

  @Test void documentsIssuedGivesRangeCountAndCancelled() {
    var csv = CaPack.documents(List.of(bill("B-2026-27-000002", "PAID"), bill("B-2026-27-000001", "PAID"), bill("B-2026-27-000003", "VOID")));
    assertTrue(csv.contains("B-2026-27-000001,B-2026-27-000003,3,1,2"), csv);
  }
  @Test void noBillsGivesOnlyTheHeader() {
    assertEquals(1, CaPack.documents(List.of()).trim().split("\r\n").length);
  }
  @Test void formulasAreDefusedButNumbersStayNumbers() {
    assertEquals("'=SUM(A1)", CaPack.cell("=SUM(A1)"));
    assertEquals("-12.50", CaPack.cell("-12.50"));
    assertEquals("\"a,b\"", CaPack.cell("a,b"));
  }
}
