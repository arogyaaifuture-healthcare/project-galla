package app.galla;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import app.galla.override.OverrideService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** H4: credit notes. One taxed item at 200.00 + 5% tax = 210.00 each, no round-off. */
class CreditNoteApiTest extends TenantApiBase {
  @Autowired OverrideService override;
  record Fx(Acct a, UUID item) {}

  Fx fixture() throws Exception {
    var a = register();
    var tax = id(post(a, "/api/v1/tax-profiles", Map.of("name", "T5", "components", List.of(Map.of("name", "CGST", "ratePercent", "2.5"), Map.of("name", "SGST", "ratePercent", "2.5")))).andExpect(status().isCreated()));
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Mains")).andExpect(status().isCreated()));
    var item = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Thali", "basePrice", "200.00")).andExpect(status().isCreated()));
    jdbc.update("update menu_items set tax_profile_id=? where id=?", tax, item);
    jdbc.update("update outlets set prices_include_tax=false, round_off_mode='NONE', service_charge_percent=0 where id=?", a.outlet());
    return new Fx(a, item);
  }
  /** A paid cash bill for the given quantity of the item. */
  UUID paidBill(Fx f, String qty, Map<String, Object> billBody) throws Exception {
    var o = id(post(f.a(), "/api/v1/orders", Map.of("outletId", f.a().outlet(), "orderType", "TAKEAWAY")).andExpect(status().isCreated()));
    post(f.a(), "/api/v1/orders/" + o + "/items", Map.of("menuItemId", f.item(), "quantity", qty)).andExpect(status().isCreated());
    var b = body(post(f.a(), "/api/v1/orders/" + o + "/bills", billBody).andExpect(status().isCreated()).andReturn());
    post(f.a(), "/api/v1/bills/" + b.get("id").asText() + "/payments", Map.of("method", "CASH", "amount", b.get("grandTotal").asText())).andExpect(status().isCreated());
    return UUID.fromString(b.get("id").asText());
  }
  UUID paidBill(Fx f, String qty) throws Exception { return paidBill(f, qty, Map.of()); }
  UUID lineOf(UUID bill) { return jdbc.queryForObject("select id from bill_lines where bill_id=? and line_type='ITEM' order by line_no limit 1", UUID.class, bill); }
  Map<String, Object> note(UUID line, String qty, String method) {
    var m = new HashMap<String, Object>(); m.put("reasonCode", "WRONG_ITEM"); m.put("reason", "Guest got the wrong dish"); m.put("refundMethod", method);
    m.put("lines", List.of(Map.of("billLineId", line, "quantity", qty, "restock", true))); return m;
  }

  @Test void aFullRefundIsNumberedReversesTheTaxBlocksAVoidAndReleasesTheCoupon() throws Exception {
    var f = fixture(); var a = f.a();
    post(a, "/api/v1/coupons", Map.of("code", "TEN", "discountType", "AMOUNT", "value", "10")).andExpect(status().isCreated());
    var bill = paidBill(f, "1", Map.of("couponCode", "TEN"));            // 190 + 9.50 tax = 199.50 -> 199.50 (no round off)
    var total = jdbc.queryForObject("select grand_total from bills where id=?", java.math.BigDecimal.class, bill);
    get(a, "/api/v1/bills/" + bill + "/refundable").andExpect(status().isOk()).andExpect(jsonPath("$.remainingTotal").value(total.toPlainString()));
    var cn = post(a, "/api/v1/bills/" + bill + "/credit-notes", note(lineOf(bill), "1", "CASH")).andExpect(status().isCreated())
        .andExpect(jsonPath("$.grandTotal").value(total.toPlainString())).andExpect(jsonPath("$.number").value(org.hamcrest.Matchers.matchesPattern("CN-\\d{4}-\\d{2}-000001")))
        .andExpect(jsonPath("$.taxTotal").value("9.50")).andExpect(jsonPath("$.taxes.length()").value(2)).andReturn();
    assertEquals("RELEASED", jdbc.queryForObject("select status from coupon_redemptions where bill_id=?", String.class, bill));
    assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='CREDIT_NOTE_CREATED'", Integer.class, a.tenant()));
    post(a, "/api/v1/bills/" + bill + "/void", Map.of("reason", "Entered by mistake")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BILL_HAS_CREDIT_NOTES"));
    post(a, "/api/v1/bills/" + bill + "/credit-notes", note(lineOf(bill), "1", "CASH")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("REFUND_EXCEEDS_QUANTITY"));
    get(a, "/api/v1/bills/" + bill + "/credit-notes").andExpect(jsonPath("$.length()").value(1));
    get(a, "/api/v1/credit-notes/" + body(cn).get("id").asText()).andExpect(status().isOk()).andExpect(jsonPath("$.billNumber").exists());
  }

  @Test void partRefundsAddUpToExactlyTheBillAndNeverMore() throws Exception {
    var f = fixture(); var a = f.a(); var bill = paidBill(f, "2");       // 420.00
    var line = lineOf(bill);
    post(a, "/api/v1/bills/" + bill + "/credit-notes", note(line, "1", "CASH")).andExpect(status().isCreated()).andExpect(jsonPath("$.grandTotal").value("210.00")).andExpect(jsonPath("$.number").value(org.hamcrest.Matchers.endsWith("000001")));
    post(a, "/api/v1/bills/" + bill + "/credit-notes", note(line, "1.5", "CASH")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("REFUND_EXCEEDS_QUANTITY"));
    post(a, "/api/v1/bills/" + bill + "/credit-notes", note(line, "1", "CASH")).andExpect(status().isCreated()).andExpect(jsonPath("$.grandTotal").value("210.00")).andExpect(jsonPath("$.number").value(org.hamcrest.Matchers.endsWith("000002")));
    get(a, "/api/v1/bills/" + bill + "/refundable").andExpect(jsonPath("$.remainingTotal").value("0.00")).andExpect(jsonPath("$.lines[0].remainingQuantity").value("0"));
    assertEquals(0, new java.math.BigDecimal("420.00").compareTo(jdbc.queryForObject("select sum(grand_total) from credit_notes where bill_id=?", java.math.BigDecimal.class, bill)));
    assertEquals(0, jdbc.queryForObject("select count(*) from payments where bill_id=? and status<>'SUCCESS'", Integer.class, bill));   // payments are never rewritten
  }

  @Test void aFractionalRefundIsProRataAndTheLastPieceTakesTheRemainder() throws Exception {
    var f = fixture(); var a = f.a(); var bill = paidBill(f, "3");       // 630.00
    var line = lineOf(bill);
    post(a, "/api/v1/bills/" + bill + "/credit-notes", note(line, "0.5", "CASH")).andExpect(status().isCreated()).andExpect(jsonPath("$.grandTotal").value("105.00"));
    post(a, "/api/v1/bills/" + bill + "/credit-notes", note(line, "2.5", "CASH")).andExpect(status().isCreated()).andExpect(jsonPath("$.grandTotal").value("525.00"));
    assertEquals(0, new java.math.BigDecimal("630.00").compareTo(jdbc.queryForObject("select sum(grand_total) from credit_notes where bill_id=?", java.math.BigDecimal.class, bill)));
    assertEquals(0, jdbc.queryForObject("select count(*) from (select component_name, sum(x.tax_amount) t from credit_note_line_taxes x join credit_note_lines l on l.id=x.credit_note_line_id join credit_notes c on c.id=l.credit_note_id where c.bill_id=? group by component_name having sum(x.tax_amount) <> 15.00) z", Integer.class, bill));
  }

  @Test void everyRefusalSaysWhy() throws Exception {
    var f = fixture(); var a = f.a(); var bill = paidBill(f, "1"); var line = lineOf(bill);
    var bad = note(line, "1", "CASH"); bad.put("reasonCode", "NOPE");
    post(a, "/api/v1/bills/" + bill + "/credit-notes", bad).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("REASON_INVALID"));
    var short1 = note(line, "1", "CASH"); short1.put("reason", "no");
    post(a, "/api/v1/bills/" + bill + "/credit-notes", short1).andExpect(status().isUnprocessableEntity());
    post(a, "/api/v1/bills/" + bill + "/credit-notes", note(line, "1", "UPI")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("REFUND_REFERENCE_REQUIRED"));
    var ref = note(line, "1", "UPI"); ref.put("refundReference", "UTR9");
    post(a, "/api/v1/bills/" + bill + "/credit-notes", ref).andExpect(status().isCreated()).andExpect(jsonPath("$.refundReference").value("UTR9"));
    post(a, "/api/v1/bills/" + bill + "/credit-notes", Map.of("reasonCode", "WRONG_ITEM", "reason", "Wrong dish", "refundMethod", "ON_ACCOUNT", "lines", List.of(Map.of("billLineId", line, "quantity", "1")))).andExpect(status().isUnprocessableEntity());
    var o = id(post(a, "/api/v1/orders", Map.of("outletId", a.outlet(), "orderType", "TAKEAWAY")).andExpect(status().isCreated()));
    post(a, "/api/v1/orders/" + o + "/items", Map.of("menuItemId", f.item(), "quantity", "1")).andExpect(status().isCreated());
    var unpaid = body(post(a, "/api/v1/orders/" + o + "/bills", Map.of()).andExpect(status().isCreated()).andReturn()).get("id").asText();
    post(a, "/api/v1/bills/" + unpaid + "/credit-notes", note(UUID.randomUUID(), "1", "CASH")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BILL_NOT_PAID"));
    post(a, "/api/v1/bills/" + bill + "/credit-notes", note(UUID.randomUUID(), "1", "CASH")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("CREDIT_LINE_OTHER_BILL"));
  }

  @Test void aCashierNeedsAManagersPinAndAnotherRestaurantSeesNothing() throws Exception {
    var f = fixture(); var a = f.a(); var cashier = staff(a, "CASHIER"); override.setPin(a.tenant(), a.user(), "4821");
    var bill = paidBill(f, "1"); var line = lineOf(bill);
    post(cashier, "/api/v1/bills/" + bill + "/credit-notes", note(line, "1", "CASH")).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("OVERRIDE_REQUIRED"));
    assertEquals(0, jdbc.queryForObject("select count(*) from credit_notes where bill_id=?", Integer.class, bill));
    var tok = body(post(cashier, "/api/v1/auth/override", Map.of("outletId", a.outlet(), "pin", "4821")).andReturn()).get("overrideToken").asText();
    mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/bills/" + bill + "/credit-notes").header("Authorization", "Bearer " + cashier.token()).header("X-Override-Token", tok).header("Idempotency-Key", "cn-" + UUID.randomUUID())
        .contentType("application/json").content(json(note(line, "1", "CASH")))).andExpect(status().isCreated());
    assertEquals(a.user(), jdbc.queryForObject("select approved_by from credit_notes where bill_id=?", UUID.class, bill));
    var other = register();
    get(other, "/api/v1/bills/" + bill + "/refundable").andExpect(status().isNotFound());
    post(other, "/api/v1/bills/" + bill + "/credit-notes", note(line, "1", "CASH")).andExpect(status().isNotFound());
  }

  @Test void aCashRefundByACashierComesOutOfTheirDrawer() throws Exception {
    var f = fixture(); var a = f.a(); var cashier = staff(a, "CASHIER"); override.setPin(a.tenant(), a.user(), "4821");
    var shift = id(post(cashier, "/api/v1/shifts", Map.of("outletId", a.outlet(), "openingFloat", "100.00")).andExpect(status().isCreated()));
    var o = id(post(cashier, "/api/v1/orders", Map.of("outletId", a.outlet(), "orderType", "TAKEAWAY")).andExpect(status().isCreated()));
    post(cashier, "/api/v1/orders/" + o + "/items", Map.of("menuItemId", f.item(), "quantity", "1")).andExpect(status().isCreated());
    var b = id(post(cashier, "/api/v1/orders/" + o + "/bills", Map.of()).andExpect(status().isCreated()));
    post(cashier, "/api/v1/bills/" + b + "/payments", Map.of("method", "CASH", "amount", "210.00")).andExpect(status().isCreated());
    get(a, "/api/v1/shifts/" + shift).andExpect(jsonPath("$.expectedCash").value("310.00"));
    var tok = body(post(cashier, "/api/v1/auth/override", Map.of("outletId", a.outlet(), "pin", "4821")).andReturn()).get("overrideToken").asText();
    mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/bills/" + b + "/credit-notes").header("Authorization", "Bearer " + cashier.token()).header("X-Override-Token", tok).header("Idempotency-Key", "cn-" + UUID.randomUUID())
        .contentType("application/json").content(json(note(lineOf(b), "1", "CASH")))).andExpect(status().isCreated());
    assertEquals(shift, jdbc.queryForObject("select shift_id from credit_notes where bill_id=?", UUID.class, b));
    get(a, "/api/v1/shifts/" + shift).andExpect(jsonPath("$.expectedCash").value("100.00"));
  }
}
