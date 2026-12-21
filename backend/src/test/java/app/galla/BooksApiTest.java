package app.galla;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The accounting books: expenses in, and the day book, profit and loss, cash book, dues, GST position and checks out. */
class BooksApiTest extends TenantApiBase {
  private static Map<String, Object> exp(Acct a, String date, String cat, String amount, String gst, String via) {
    return Map.of("outletId", a.outlet().toString(), "date", date, "category", cat, "amount", amount, "gst", gst, "paidVia", via);
  }
  private static String q(Acct a, LocalDate f, LocalDate t) { return "?outletId=" + a.outlet() + "&from=" + f + "&to=" + t; }

  @Test void expensesGoThroughTheBooks() throws Exception {
    var a = register(); var today = LocalDate.now();
    var id = id(post(a, "/api/v1/books/expenses", exp(a, today.toString(), "Rent", "1200.00", "200.00", "CASH")).andExpect(status().isOk())
        .andExpect(jsonPath("$.category").value("Rent")).andExpect(jsonPath("$.amount").value("1200.00")).andExpect(jsonPath("$.voided").value(false)));
    post(a, "/api/v1/books/expenses", exp(a, today.toString(), "Electricity", "500", "0", "UPI")).andExpect(status().isOk());

    get(a, "/api/v1/books/expenses" + q(a, today.minusDays(1), today.plusDays(1))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));

    var from = today.minusDays(1); var to = today.plusDays(1);
    get(a, "/api/v1/books/day-book" + q(a, from, to)).andExpect(status().isOk()).andExpect(jsonPath("$.totals.expenses").value("1700.00"))
        .andExpect(jsonPath("$.rows.length()").value(2)).andExpect(jsonPath("$.rows[?(@.kind=='EXPENSE')].party").isNotEmpty());
    // costs are without GST: 1000 + 500, so with no sales the profit is -1500
    get(a, "/api/v1/books/profit-loss" + q(a, from, to)).andExpect(status().isOk()).andExpect(jsonPath("$.expensesTotal").value("1500.00")).andExpect(jsonPath("$.netProfit").value("-1500.00"))
        .andExpect(jsonPath("$.expenses[0].name").value("Rent")).andExpect(jsonPath("$.previous.profit").value("0.00"));
    get(a, "/api/v1/books/gst-position" + q(a, from, to)).andExpect(status().isOk()).andExpect(jsonPath("$.inputOnExpenses").value("200.00")).andExpect(jsonPath("$.netPayable").value("-200.00"));
    var cash = body(get(a, "/api/v1/books/cash-book" + q(a, from, to)).andExpect(status().isOk()).andReturn());
    boolean sawCash = false;
    for (var r : cash.get("rows")) if ("CASH".equals(r.get("method").asText())) { sawCash = true; assertEquals("1200.00", r.get("expenses").asText()); assertEquals("-1200.00", r.get("net").asText()); }
    assertTrue(sawCash);
    get(a, "/api/v1/books/checks" + q(a, from, to)).andExpect(status().isOk()).andExpect(jsonPath("$.findings.length()").value(org.hamcrest.Matchers.greaterThan(0)));

    post(a, "/api/v1/books/expenses/" + id + "/void", Map.of("reason", "Entered twice")).andExpect(status().isOk()).andExpect(jsonPath("$.voided").value(true));
    post(a, "/api/v1/books/expenses/" + id + "/void", Map.of("reason", "Entered twice")).andExpect(status().isConflict());
    get(a, "/api/v1/books/profit-loss" + q(a, from, to)).andExpect(jsonPath("$.expensesTotal").value("500.00"));
    assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='EXPENSE_VOIDED'", Integer.class, a.tenant()));
  }

  @Test void caPackIsAZipOfWorkingSheetsForOwnerAndAccountantOnly() throws Exception {
    var a = register(); var today = LocalDate.now();
    post(a, "/api/v1/books/expenses", exp(a, today.toString(), "Rent", "1180.00", "180.00", "CASH")).andExpect(status().isOk());
    var bytes = get(a, "/api/v1/books/ca-pack.zip" + q(a, today, today)).andExpect(status().isOk()).andExpect(header().string("Content-Type", "application/zip")).andReturn().getResponse().getContentAsByteArray();
    var names = new java.util.ArrayList<String>(); var texts = new java.util.HashMap<String, String>();
    try (var zin = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(bytes))) {
      java.util.zip.ZipEntry e;
      while ((e = zin.getNextEntry()) != null) { names.add(e.getName()); texts.put(e.getName(), new String(zin.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)); }
    }
    assertEquals(11, names.size(), names.toString());
    assertTrue(texts.get("00_READ_ME_FIRST.txt").contains("not a return"), "says plainly it is a working paper");
    assertTrue(texts.get("05_GSTR1_table13_documents_issued.csv").startsWith("\uFEFFNature of document"));
    assertTrue(texts.get("06_GSTR3B_working.csv").contains("3.1(a)"));
    assertTrue(texts.get("06_GSTR3B_working.csv").contains("180.00"), "input tax typed against the expense is carried");
    assertTrue(texts.get("08_expenses.csv").contains("Rent"));
    assertTrue(texts.get("10_tally_expense_vouchers.xml").contains("<LEDGERNAME>Input GST</LEDGERNAME>"));
    get(staff(a, "MANAGER"), "/api/v1/books/ca-pack.zip" + q(a, today, today)).andExpect(status().isForbidden());
    get(staff(a, "ACCOUNTANT"), "/api/v1/books/ca-pack.zip" + q(a, today, today)).andExpect(status().isOk());
    get(a, "/api/v1/books/ca-pack.zip" + q(a, today, today.minusDays(3))).andExpect(status().isUnprocessableEntity());
    get(a, "/api/v1/books/ca-pack.zip?outletId=" + UUID.randomUUID() + "&from=" + today + "&to=" + today).andExpect(status().isNotFound());
  }

  @Test void tallyExpenseVouchersBalanceAndSkipCancelledOnes() throws Exception {
    var a = register(); var today = LocalDate.now();
    post(a, "/api/v1/books/expenses", exp(a, today.toString(), "Rent", "1180.00", "180.00", "CASH")).andExpect(status().isOk());
    var gone = id(post(a, "/api/v1/books/expenses", exp(a, today.toString(), "Mistake", "77.00", "0", "UPI")).andExpect(status().isOk()));
    post(a, "/api/v1/books/expenses/" + gone + "/void", Map.of("reason", "typed twice")).andExpect(status().isOk());
    var xml = get(a, "/api/v1/books/tally-expenses.xml" + q(a, today, today)).andExpect(status().isOk()).andExpect(header().string("Content-Type", "application/xml")).andReturn().getResponse().getContentAsString();
    assertTrue(xml.contains("VCHTYPE=\"Payment\""));
    assertTrue(xml.contains("<LEDGERNAME>Rent</LEDGERNAME><ISDEEMEDPOSITIVE>Yes</ISDEEMEDPOSITIVE><AMOUNT>-1000.00</AMOUNT>"), xml);
    assertTrue(xml.contains("<LEDGERNAME>Input GST</LEDGERNAME><ISDEEMEDPOSITIVE>Yes</ISDEEMEDPOSITIVE><AMOUNT>-180.00</AMOUNT>"), xml);
    assertTrue(xml.contains("<ISDEEMEDPOSITIVE>No</ISDEEMEDPOSITIVE><AMOUNT>1180.00</AMOUNT>"), xml);
    assertFalse(xml.contains("Mistake"), "cancelled expenses are not exported");
    get(staff(a, "MANAGER"), "/api/v1/books/tally-expenses.xml" + q(a, today, today)).andExpect(status().isForbidden());
  }

  @Test void badExpensesAreRefused() throws Exception {
    var a = register(); var today = LocalDate.now();
    post(a, "/api/v1/books/expenses", exp(a, today.plusDays(3).toString(), "Rent", "100", "0", "CASH")).andExpect(status().isUnprocessableEntity());
    post(a, "/api/v1/books/expenses", exp(a, today.toString(), "Rent", "100", "150", "CASH")).andExpect(status().isUnprocessableEntity());
    post(a, "/api/v1/books/expenses", exp(a, today.toString(), "Rent", "0", "0", "CASH")).andExpect(status().isUnprocessableEntity());
    post(a, "/api/v1/books/expenses", exp(a, today.toString(), "Rent", "100", "0", "BARTER")).andExpect(status().isUnprocessableEntity());
    post(a, "/api/v1/books/expenses", exp(a, today.toString(), " ", "100", "0", "CASH")).andExpect(status().isUnprocessableEntity());
    post(a, "/api/v1/books/expenses", exp(a, today.minusYears(3).toString(), "Rent", "100", "0", "CASH")).andExpect(status().isUnprocessableEntity());
    get(a, "/api/v1/books/day-book" + q(a, today, today.minusDays(2))).andExpect(status().isUnprocessableEntity());
    get(a, "/api/v1/books/day-book" + q(a, today.minusDays(400), today)).andExpect(status().isUnprocessableEntity());
  }

  @Test void vendorDuesShowWhatIsOverdue() throws Exception {
    var a = register(); var today = LocalDate.now();
    var vendor = jdbc.queryForObject("insert into vendors (tenant_id, name) values (?, 'Fresh Veg') returning id", UUID.class, a.tenant());
    jdbc.update("""
        insert into goods_receipts (tenant_id, outlet_id, vendor_id, grn_number, status, invoice_number, invoice_date, due_date, subtotal, tax_total, total_amount, created_by, posted_by, posted_at)
        values (?, ?, ?, 'GRN-1', 'POSTED', 'INV-1', ?, ?, 1000, 50, 1050, ?, ?, now())""", a.tenant(), a.outlet(), vendor, today.minusDays(20), today.minusDays(10), a.user(), a.user());
    get(a, "/api/v1/books/dues?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.vendors[0].vendor").value("Fresh Veg"))
        .andExpect(jsonPath("$.vendors[0].outstanding").value("1050.00")).andExpect(jsonPath("$.vendorOverdue").value("1050.00"));
    var from = today.minusDays(30);
    get(a, "/api/v1/books/day-book" + q(a, from, today)).andExpect(jsonPath("$.totals.purchases").value("1050.00"));
    get(a, "/api/v1/books/profit-loss" + q(a, from, today)).andExpect(jsonPath("$.purchases").value("1000.00")).andExpect(jsonPath("$.netProfit").value("-1000.00"));
    get(a, "/api/v1/books/gst-position" + q(a, from, today)).andExpect(jsonPath("$.inputOnPurchases").value("50.00"));
    get(a, "/api/v1/books/checks" + q(a, from, today)).andExpect(jsonPath("$.findings[?(@.title=='Vendor bills are overdue')]").isNotEmpty());
  }

  @Test void rolesAndTenants() throws Exception {
    var a = register(); var other = register(); var today = LocalDate.now();
    var id = id(post(a, "/api/v1/books/expenses", exp(a, today.toString(), "Gas", "300", "0", "CASH")).andExpect(status().isOk()));
    var cashier = staff(a, "CASHIER");
    get(cashier, "/api/v1/books/day-book" + q(a, today, today)).andExpect(status().isForbidden());
    post(cashier, "/api/v1/books/expenses", exp(a, today.toString(), "Gas", "300", "0", "CASH")).andExpect(status().isForbidden());
    var manager = staff(a, "MANAGER");
    get(manager, "/api/v1/books/profit-loss" + q(a, today, today)).andExpect(status().isOk());
    post(manager, "/api/v1/books/expenses", exp(a, today.toString(), "Cleaning", "50", "0", "CASH")).andExpect(status().isOk());
    post(manager, "/api/v1/books/expenses/" + id + "/void", Map.of("reason", "not mine")).andExpect(status().isForbidden());
    var accountant = staff(a, "ACCOUNTANT");
    post(accountant, "/api/v1/books/expenses/" + id + "/void", Map.of("reason", "duplicate entry")).andExpect(status().isOk());
    post(a, "/api/v1/books/expenses", Map.of("outletId", a.outlet().toString(), "date", today.toString(), "category", "Misc", "vendor", "=HYPERLINK(\"x\")", "amount", "10", "paidVia", "CASH")).andExpect(status().isOk());
    var csv = get(accountant, "/api/v1/books/expenses.csv" + q(a, today, today)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertTrue(csv.contains("Date,Category,Paid to,Amount"), csv);
    assertTrue(csv.contains("CANCELLED"), "the cancelled entry is marked");
    assertFalse(csv.contains(",=HYPERLINK"), "a formula must be defused");
    get(a, "/api/v1/books/day-book.csv" + q(a, today, today)).andExpect(status().isOk());
    get(a, "/api/v1/books/nonsense.csv" + q(a, today, today)).andExpect(status().isUnprocessableEntity());
    get(manager, "/api/v1/books/expenses.csv" + q(a, today, today)).andExpect(status().isForbidden());
    // another business sees nothing of this one
    get(other, "/api/v1/books/day-book" + q(a, today, today)).andExpect(status().isNotFound());
    post(other, "/api/v1/books/expenses/" + id + "/void", Map.of("reason", "not yours")).andExpect(status().isNotFound());
    post(other, "/api/v1/books/expenses", exp(a, today.toString(), "Gas", "1", "0", "CASH")).andExpect(status().isNotFound());
    assertEquals(List.of(), body(get(other, "/api/v1/books/expenses" + q(other, today, today)).andReturn()).findValuesAsText("id"));
  }
}
