package app.galla;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

class ShiftApiTest extends TenantApiBase {
  UUID bill(Acct owner, Acct a, String price) throws Exception {
    var cat = id(post(owner, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Mains " + UUID.randomUUID())).andExpect(status().isCreated()));
    var item = id(post(owner, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Paneer", "basePrice", price)).andExpect(status().isCreated()));
    var o = id(post(a, "/api/v1/orders", Map.of("outletId", a.outlet(), "orderType", "TAKEAWAY")).andExpect(status().isCreated()));
    post(a, "/api/v1/orders/" + o + "/items", Map.of("menuItemId", item, "quantity", "1")).andExpect(status().isCreated());
    return id(post(a, "/api/v1/orders/" + o + "/bills", Map.of()).andExpect(status().isCreated()));
  }
  UUID open(Acct a, String float_) throws Exception { return id(post(a, "/api/v1/shifts", Map.of("outletId", a.outlet(), "openingFloat", float_)).andExpect(status().isCreated())); }
  void pay(Acct a, UUID bill, String method, String amount, String tendered) throws Exception {
    var m = new HashMap<String, Object>(); m.put("method", method); m.put("amount", amount); if (tendered != null) m.put("tenderedAmount", tendered);
    post(a, "/api/v1/bills/" + bill + "/payments", m).andExpect(status().isCreated());
  }
  Map<String, Object> move(String kind, String amount, String reason) { return Map.of("kind", kind, "amount", amount, "reasonCode", reason); }
  org.springframework.test.web.servlet.ResultActions delete(Acct a, String url) throws Exception { return mvc.perform(MockMvcRequestBuilders.delete(url).header("Authorization", "Bearer " + a.token())); }

  @Test void drawerMathCountsAppliedCashTipsMovementsAndVarianceNeedsANote() throws Exception {
    var owner = register(); var cashier = staff(owner, "CASHIER");
    var s = open(cashier, "2000.00");
    var b = bill(owner, cashier, "340.00");
    pay(cashier, b, "CASH", "340.00", "500.00");                                           // 160 change goes back to the guest, so only 340 stays in the drawer
    var b2 = bill(owner, cashier, "100.00"); pay(cashier, b2, "CARD", "100.00", null);           // card money is not in the drawer
    post(cashier, "/api/v1/shifts/" + s + "/movements", move("PAY_OUT", "100.00", "SUPPLIER_PAYMENT")).andExpect(status().isCreated());
    post(cashier, "/api/v1/shifts/" + s + "/movements", move("DROP", "1000.00", "BANK_DEPOSIT")).andExpect(status().isCreated());
    post(cashier, "/api/v1/shifts/" + s + "/movements", move("PAY_IN", "50.00", "CHANGE_FLOAT")).andExpect(status().isCreated());
    // the cashier counts first: no expected figure while the shift is open
    get(cashier, "/api/v1/shifts/" + s).andExpect(status().isOk()).andExpect(jsonPath("$.expectedCash").doesNotExist()).andExpect(jsonPath("$.totals.cashPayments").value("340.00")).andExpect(jsonPath("$.movements", hasSize(3)))
        .andExpect(jsonPath("$.byMethod", hasSize(2)));
    // expected = 2000 + 340 + 50 - 100 - 1000 = 1290
    get(owner, "/api/v1/shifts/" + s).andExpect(jsonPath("$.expectedCash").value("1290.00"));
    post(cashier, "/api/v1/shifts/" + s + "/close", Map.of("countedCash", "1280.00")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("SHIFT_NOTE_REQUIRED"));
    post(cashier, "/api/v1/shifts/" + s + "/close", Map.of("countedCash", "1280.00", "note", "Gave a wrong change once")).andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CLOSED")).andExpect(jsonPath("$.expectedCash").value("1290.00")).andExpect(jsonPath("$.variance").value("-10.00")).andExpect(jsonPath("$.countedCash").value("1280.00"));
    post(cashier, "/api/v1/shifts/" + s + "/close", Map.of("countedCash", "1290.00")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SHIFT_NOT_OPEN"));
    post(cashier, "/api/v1/shifts/" + s + "/movements", move("PAY_IN", "5.00", "CHANGE_FLOAT")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SHIFT_NOT_OPEN"));
    assertEquals(2, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action in ('SHIFT_CLOSED','SHIFT_VARIANCE')", Integer.class, owner.tenant()));
    assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='SHIFT_OPENED'", Integer.class, owner.tenant()));
  }
  @Test void exactCountNeedsNoNoteAndANewShiftCanBeOpenedAfterClosing() throws Exception {
    var owner = register(); var s = open(owner, "100.00");
    post(owner, "/api/v1/shifts/" + s + "/close", Map.of("countedCash", "100")).andExpect(status().isOk()).andExpect(jsonPath("$.variance").value("0.00"));
    post(owner, "/api/v1/shifts", Map.of("outletId", owner.outlet(), "openingFloat", "0")).andExpect(status().isCreated());
  }
  @Test void oneOpenShiftPerCashierAndValidation() throws Exception {
    var owner = register(); var cashier = staff(owner, "CASHIER");
    get(cashier, "/api/v1/shifts/current?outletId=" + owner.outlet()).andExpect(status().isNoContent());
    var s = open(cashier, "0");
    post(cashier, "/api/v1/shifts", Map.of("outletId", owner.outlet(), "openingFloat", "10")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SHIFT_ALREADY_OPEN"));
    get(cashier, "/api/v1/shifts/current?outletId=" + owner.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(s.toString()));
    post(owner, "/api/v1/shifts", Map.of("outletId", owner.outlet(), "openingFloat", "-5")).andExpect(status().isUnprocessableEntity());
    post(owner, "/api/v1/shifts", Map.of("outletId", owner.outlet(), "openingFloat", "1.234")).andExpect(status().isUnprocessableEntity());
    post(owner, "/api/v1/shifts", Map.of("outletId", UUID.randomUUID(), "openingFloat", "0")).andExpect(status().isNotFound());
    post(owner, "/api/v1/shifts", Map.of("outletId", owner.outlet(), "openingFloat", "0", "deviceId", UUID.randomUUID())).andExpect(status().isNotFound());
    post(cashier, "/api/v1/shifts/" + s + "/movements", move("PAY_OUT", "0", "PETTY_CASH")).andExpect(status().isUnprocessableEntity());
    post(cashier, "/api/v1/shifts/" + s + "/movements", move("PAY_OUT", "5", "NOT_A_REASON")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("REASON_INVALID"));
    post(cashier, "/api/v1/shifts/" + s + "/movements", move("STEAL", "5", "PETTY_CASH")).andExpect(status().isUnprocessableEntity());
  }
  @Test void shiftsRequiredBlocksPaymentsUntilAShiftIsOpenAndStampsThem() throws Exception {
    var owner = register(); var cashier = staff(owner, "CASHIER");
    jdbc.update("update outlets set shifts_required=true where id=?", owner.outlet());
    var b = bill(owner, cashier, "200.00");
    post(cashier, "/api/v1/bills/" + b + "/payments", Map.of("method", "CASH", "amount", "200.00")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SHIFT_REQUIRED"));
    post(cashier, "/api/v1/bills/" + b + "/upi-qr", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SHIFT_REQUIRED"));
    assertEquals(0, jdbc.queryForObject("select count(*) from payments where bill_id=?", Integer.class, b));
    var s = open(cashier, "0");
    pay(cashier, b, "CASH", "200.00", null);
    assertEquals(s, jdbc.queryForObject("select shift_id from payments where bill_id=?", UUID.class, b));
    // a different cashier's shift never receives this cashier's payment
    var other = staff(owner, "CASHIER"); var os = open(other, "0");
    var b2 = bill(owner, cashier, "50.00"); pay(cashier, b2, "CASH", "50.00", null);
    assertEquals(s, jdbc.queryForObject("select shift_id from payments where bill_id=?", UUID.class, b2));
    get(owner, "/api/v1/shifts/" + os).andExpect(jsonPath("$.totals.cashPayments").value("0.00"));
  }
  @Test void withoutTheSwitchPaymentsStillWorkWithAndWithoutAShift() throws Exception {
    var owner = register(); var cashier = staff(owner, "CASHIER");
    var b = bill(owner, cashier, "80.00"); pay(cashier, b, "CASH", "80.00", null);
    assertNull(jdbc.queryForObject("select shift_id from payments where bill_id=?", UUID.class, b));
    var s = open(cashier, "0"); var b2 = bill(owner, cashier, "20.00"); pay(cashier, b2, "CASH", "20.00", null);
    assertEquals(s, jdbc.queryForObject("select shift_id from payments where bill_id=?", UUID.class, b2));
  }
  @Test void cashierSeesOnlyOwnShiftManagerSeesAllAndCanCloseForSomeone() throws Exception {
    var owner = register(); var c1 = staff(owner, "CASHIER"); var c2 = staff(owner, "CASHIER"); var mgr = staff(owner, "MANAGER");
    var s1 = open(c1, "100"); var s2 = open(c2, "200");
    get(c1, "/api/v1/shifts/" + s2).andExpect(status().isForbidden());
    post(c1, "/api/v1/shifts/" + s2 + "/close", Map.of("countedCash", "200")).andExpect(status().isForbidden());
    post(c1, "/api/v1/shifts/" + s2 + "/movements", move("PAY_IN", "5", "CHANGE_FLOAT")).andExpect(status().isForbidden());
    get(c1, "/api/v1/shifts?outletId=" + owner.outlet()).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].id").value(s1.toString()));
    get(mgr, "/api/v1/shifts?outletId=" + owner.outlet()).andExpect(jsonPath("$", hasSize(2)));
    post(mgr, "/api/v1/shifts/" + s2 + "/close", Map.of("countedCash", "200", "handoverTo", c1.user())).andExpect(status().isOk()).andExpect(jsonPath("$.closedBy").value("Staff MANAGER")).andExpect(jsonPath("$.handoverTo").value("Staff CASHIER"));
    post(mgr, "/api/v1/shifts/" + s1 + "/close", Map.of("countedCash", "100", "handoverTo", c1.user())).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("HANDOVER_INVALID"));
    post(mgr, "/api/v1/shifts/" + s1 + "/close", Map.of("countedCash", "100", "handoverTo", UUID.randomUUID())).andExpect(status().isUnprocessableEntity());
    get(mgr, "/api/v1/shifts?outletId=" + owner.outlet() + "&date=nope").andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("BAD_DATE"));
  }
  @Test void kitchenStaffAndOtherRestaurantsAreKeptOut() throws Exception {
    var owner = register(); var kitchen = staff(owner, "KITCHEN"); var other = register();
    var s = open(owner, "0");
    get(kitchen, "/api/v1/shifts?outletId=" + owner.outlet()).andExpect(status().isForbidden());
    get(other, "/api/v1/shifts/" + s).andExpect(status().isNotFound());
    post(other, "/api/v1/shifts/" + s + "/close", Map.of("countedCash", "0")).andExpect(status().isNotFound());
    post(other, "/api/v1/shifts", Map.of("outletId", owner.outlet(), "openingFloat", "0")).andExpect(status().isNotFound());
    get(other, "/api/v1/shifts?outletId=" + owner.outlet()).andExpect(status().isNotFound());
  }
  @Test void dayCloseIsBlockedWhileAShiftIsOpenAndCashMovementsCannotBeEditedInTheDatabase() throws Exception {
    var owner = register(); var s = open(owner, "0");
    post(owner, "/api/v1/shifts/" + s + "/movements", move("PAY_IN", "5", "CHANGE_FLOAT")).andExpect(status().isCreated());
    var body = new HashMap<String, Object>(); body.put("outletId", owner.outlet()); body.put("countedCash", "0"); body.put("openingCash", "0"); body.put("force", false);
    post(owner, "/api/v1/day-closing/close", body).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OPEN_SHIFTS_EXIST"));
    assertThrows(Exception.class, () -> jdbc.update("update cash_movements set amount=1 where shift_id=?", s));
    assertThrows(Exception.class, () -> jdbc.update("delete from cash_movements where shift_id=?", s));
    post(owner, "/api/v1/shifts/" + s + "/close", Map.of("countedCash", "5")).andExpect(status().isOk());
  }
}
