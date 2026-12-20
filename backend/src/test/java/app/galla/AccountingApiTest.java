package app.galla;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import app.galla.override.OverrideService;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** S2: the accountant's reports and the Tally file, checked against bills made through the real billing flow. */
class AccountingApiTest extends TenantApiBase {
  @Autowired OverrideService override;
  ResultActions put(Acct a, String url, Object body) throws Exception {
    return mvc.perform(MockMvcRequestBuilders.put(url).header("Authorization", "Bearer " + a.token()).contentType("application/json").content(json(body)));
  }
  record Shop(Acct a, UUID item, LocalDate today) {}
  /** One item at 100 with 5% GST (2.5 + 2.5), prices exclusive of tax, no rounding. */
  Shop shop() throws Exception {
    var a = register(); override.setPin(a.tenant(), a.user(), "4821");
    var tax = id(post(a, "/api/v1/tax-profiles", Map.of("name", "T5", "components", List.of(Map.of("name", "CGST", "ratePercent", "2.5"), Map.of("name", "SGST", "ratePercent", "2.5")))).andExpect(status().isCreated()));
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Mains")).andExpect(status().isCreated()));
    var item = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Thali", "basePrice", "100.00")).andExpect(status().isCreated()));
    jdbc.update("update menu_items set tax_profile_id=?, hsn_sac_code='996331' where id=?", tax, item);
    jdbc.update("update outlets set prices_include_tax=false, round_off_mode='NONE', service_charge_percent=0, tax_registration_no='27AAPFU0939F1ZV' where id=?", a.outlet());
    var today = jdbc.queryForObject("select (now() at time zone timezone - make_interval(hours => day_start_hour))::date from outlets where id=?", LocalDate.class, a.outlet());
    return new Shop(a, item, today);
  }
  UUID bill(Shop s) throws Exception {
    var o = id(post(s.a(), "/api/v1/orders", Map.of("outletId", s.a().outlet(), "orderType", "TAKEAWAY")).andExpect(status().isCreated()));
    post(s.a(), "/api/v1/orders/" + o + "/items", Map.of("menuItemId", s.item(), "quantity", "1")).andExpect(status().isCreated());
    return id(post(s.a(), "/api/v1/orders/" + o + "/bills", Map.of()).andExpect(status().isCreated()));
  }
  /** Four bills: B1 paid in cash, B2 unpaid, B3 voided, B4 unpaid with a buyer GSTIN; plus one credit note of 52.50 refunded in cash. */
  Shop busyDay() throws Exception {
    var s = shop(); var a = s.a();
    var b1 = bill(s); post(a, "/api/v1/bills/" + b1 + "/payments", Map.of("method", "CASH", "amount", "105.00", "tenderedAmount", "105.00")).andExpect(status().isCreated());
    bill(s);
    var b3 = bill(s); post(a, "/api/v1/bills/" + b3 + "/void", Map.of("reason", "Customer left the table")).andExpect(status().isOk());
    var b4 = bill(s); jdbc.update("update bills set buyer_gstin='29AABCU9603R1ZX', buyer_legal_name='Acme, Foods', place_of_supply_state_code='29' where id=?", b4);
    jdbc.update("insert into credit_notes(id,tenant_id,outlet_id,bill_id,fiscal_year,cn_seq,cn_number,business_date,reason_code,reason,refund_method,taxable_total,tax_total,total_before_round_off,round_off,grand_total,approved_by,created_by) "
        + "values (gen_random_uuid(),?,?,?,'2026-27',1,'CN-2026-27-000001',?,'WRONG_ITEM','Wrong item served','CASH',50.00,2.50,52.50,0,52.50,?,?)", a.tenant(), a.outlet(), b1, s.today(), a.user(), a.user());
    return s;
  }
  String q(Shop s) { return "outletId=" + s.a().outlet() + "&from=" + s.today() + "&to=" + s.today(); }

  @Test void salesRegisterListsEveryBillWithItsTaxSplitAndShowsVoidsAsVoid() throws Exception {
    var s = busyDay();
    get(s.a(), "/api/v1/accounting/sales-register?" + q(s)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(4))
        .andExpect(jsonPath("$[0].taxable").value("100.00")).andExpect(jsonPath("$[0].cgst").value("2.50")).andExpect(jsonPath("$[0].sgst").value("2.50")).andExpect(jsonPath("$[0].tax").value("5.00")).andExpect(jsonPath("$[0].total").value("105.00"))
        .andExpect(jsonPath("$[0].paidBy").value("CASH")).andExpect(jsonPath("$[1].paidBy").value("")).andExpect(jsonPath("$[2].status").value("VOID")).andExpect(jsonPath("$[3].buyerGstin").value("29AABCU9603R1ZX"));
  }

  @Test void gstSummarySplitsB2cB2bHsnAndCreditNotesAndLeavesOutVoids() throws Exception {
    var s = busyDay();
    get(s.a(), "/api/v1/accounting/gst-summary?" + q(s)).andExpect(status().isOk()).andExpect(jsonPath("$.gstin").value("27AAPFU0939F1ZV"))
        .andExpect(jsonPath("$.b2cByRate.length()").value(1)).andExpect(jsonPath("$.b2cByRate[0].ratePercent").value("5")).andExpect(jsonPath("$.b2cByRate[0].taxable").value("200.00")).andExpect(jsonPath("$.b2cByRate[0].cgst").value("5.00")).andExpect(jsonPath("$.b2cByRate[0].sgst").value("5.00")).andExpect(jsonPath("$.b2cByRate[0].tax").value("10.00"))
        .andExpect(jsonPath("$.b2b.length()").value(1)).andExpect(jsonPath("$.b2b[0].buyerName").value("Acme, Foods")).andExpect(jsonPath("$.b2b[0].taxable").value("100.00")).andExpect(jsonPath("$.b2b[0].total").value("105.00"))
        .andExpect(jsonPath("$.hsn[0].hsn").value("996331")).andExpect(jsonPath("$.hsn[0].taxable").value("300.00")).andExpect(jsonPath("$.hsn[0].quantity").value("3"))
        .andExpect(jsonPath("$.creditNotes.count").value(1)).andExpect(jsonPath("$.creditNotes.total").value("52.50")).andExpect(jsonPath("$.totalTaxable").value("300.00")).andExpect(jsonPath("$.totalTax").value("15.00"));
  }

  @Test void paymentsSettleByMethodAndSubtractRefunds() throws Exception {
    var s = busyDay();
    get(s.a(), "/api/v1/accounting/payments?" + q(s)).andExpect(status().isOk()).andExpect(jsonPath("$.methods.length()").value(1)).andExpect(jsonPath("$.methods[0].method").value("CASH")).andExpect(jsonPath("$.methods[0].collected").value("105.00"))
        .andExpect(jsonPath("$.methods[0].refunded").value("52.50")).andExpect(jsonPath("$.methods[0].net").value("52.50")).andExpect(jsonPath("$.totalCollected").value("105.00"));
    get(s.a(), "/api/v1/accounting/credit-notes?" + q(s)).andExpect(status().isOk()).andExpect(jsonPath("$[0].number").value("CN-2026-27-000001")).andExpect(jsonPath("$[0].refundMethod").value("CASH")).andExpect(jsonPath("$[0].total").value("52.50"));
  }

  @Test void csvDownloadsAreAttachmentsWithSafeCells() throws Exception {
    var s = busyDay();
    var r = get(s.a(), "/api/v1/accounting/export/register.csv?" + q(s)).andExpect(status().isOk()).andExpect(header().string("Content-Disposition", containsString("attachment"))).andExpect(content().contentTypeCompatibleWith("text/csv")).andReturn();
    var text = r.getResponse().getContentAsString(StandardCharsets.UTF_8);
    assertTrue(text.startsWith("\uFEFFDate,Bill number,Status,Customer"));
    assertEquals(5, text.trim().split("\r\n").length, "header plus four bills");
    var gst = get(s.a(), "/api/v1/accounting/export/gst.csv?" + q(s)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    assertTrue(gst.contains("\"Acme, Foods\"") && gst.contains("996331") && gst.contains("check with your accountant"));
    get(s.a(), "/api/v1/accounting/export/payments.csv?" + q(s)).andExpect(status().isOk());
    get(s.a(), "/api/v1/accounting/export/credit-notes.csv?" + q(s)).andExpect(status().isOk());
    get(s.a(), "/api/v1/accounting/export/nonsense.csv?" + q(s)).andExpect(status().isNotFound());
    assertEquals(4, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='ACCOUNTING_EXPORT'", Integer.class, s.a().tenant()), "each successful download is recorded (the unknown report is not)");
  }

  @Test void tallyFileBalancesAndUsesTheSavedLedgerNames() throws Exception {
    var s = busyDay(); var a = s.a();
    put(a, "/api/v1/accounting/settings", Map.of("companyName", "Spice & Co", "ledgers", Map.of("cash", "Cash in hand", "salesTemplate", "Food sales {rate}%"))).andExpect(status().isOk()).andExpect(jsonPath("$.ledgers.cash").value("Cash in hand"));
    var xml = get(a, "/api/v1/accounting/export/tally.xml?" + q(s)).andExpect(status().isOk()).andExpect(content().contentTypeCompatibleWith("application/xml")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    var doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    var vouchers = doc.getElementsByTagName("VOUCHER"); assertEquals(2, vouchers.getLength(), "one sales voucher and one credit note voucher");
    for (int i = 0; i < vouchers.getLength(); i++) {
      var amounts = ((org.w3c.dom.Element) vouchers.item(i)).getElementsByTagName("AMOUNT"); var total = BigDecimal.ZERO;
      for (int j = 0; j < amounts.getLength(); j++) total = total.add(new BigDecimal(amounts.item(j).getTextContent()));
      assertEquals(0, total.signum(), "voucher " + i + " balances");
    }
    assertTrue(xml.contains("<LEDGERNAME>Food sales 5%</LEDGERNAME>") && xml.contains("<LEDGERNAME>Cash in hand</LEDGERNAME>") && xml.contains("<SVCURRENTCOMPANY>Spice &amp; Co</SVCURRENTCOMPANY>"));
    assertTrue(xml.contains("<AMOUNT>300.00</AMOUNT>") && xml.contains("<AMOUNT>-105.00</AMOUNT>") && xml.contains("<AMOUNT>-210.00</AMOUNT>"), "sales 300, cash 105 received, 210 unpaid");
  }

  @Test void rolesRangesAndTenantsAreChecked() throws Exception {
    var s = busyDay(); var a = s.a(); var manager = staff(a, "MANAGER"); var cashier = staff(a, "CASHIER"); var accountant = staff(a, "ACCOUNTANT");
    var url = "/api/v1/accounting/sales-register?" + q(s);
    get(cashier, url).andExpect(status().isForbidden());
    get(manager, url).andExpect(status().isOk());
    get(manager, "/api/v1/accounting/export/register.csv?" + q(s)).andExpect(status().isForbidden());
    get(accountant, "/api/v1/accounting/export/register.csv?" + q(s)).andExpect(status().isOk());
    get(accountant, "/api/v1/accounting/export/tally.xml?" + q(s)).andExpect(status().isOk());
    put(manager, "/api/v1/accounting/settings", Map.of("ledgers", Map.of())).andExpect(status().isForbidden());
    put(accountant, "/api/v1/accounting/settings", Map.of("ledgers", Map.of("cash", "Petty cash"))).andExpect(status().isOk());
    get(a, "/api/v1/accounting/sales-register?outletId=" + a.outlet() + "&from=" + s.today().minusDays(400) + "&to=" + s.today()).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("RANGE_TOO_LONG"));
    get(a, "/api/v1/accounting/sales-register?outletId=" + a.outlet() + "&from=" + s.today() + "&to=" + s.today().minusDays(1)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("DATES_BACKWARDS"));
    get(register(), url).andExpect(status().isNotFound());                                       // someone else's outlet
    get(a, "/api/v1/accounting/sales-register?outletId=" + a.outlet() + "&from=" + s.today().plusDays(5) + "&to=" + s.today().plusDays(6)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
  }

  @Test void ledgerSettingsAreValidated() throws Exception {
    var a = shop().a(); var url = "/api/v1/accounting/settings";
    get(a, url).andExpect(status().isOk()).andExpect(jsonPath("$.ledgers.cash").value("Cash")).andExpect(jsonPath("$.defaults.salesTemplate").value("Sales {rate}%"));
    put(a, url, Map.of("ledgers", Map.of("nonsense", "X"))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("UNKNOWN_LEDGER"));
    put(a, url, Map.of("ledgers", Map.of("salesTemplate", "Sales"))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("BAD_SALES_LEDGER"));
    put(a, url, Map.of("ledgers", Map.of("cash", " "))).andExpect(status().isUnprocessableEntity());
    put(a, url, Map.of("companyName", "Spice", "ledgers", Map.of("cash", "Till"))).andExpect(status().isOk()).andExpect(jsonPath("$.companyName").value("Spice")).andExpect(jsonPath("$.ledgers.cash").value("Till")).andExpect(jsonPath("$.ledgers.upi").value("UPI receipts"));
  }
}
