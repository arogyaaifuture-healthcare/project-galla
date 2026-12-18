package app.galla;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;
import app.galla.override.OverrideService;

/** H3: coupons, complimentary (NC) bills and tips. One taxed item of 200.00 at 5% tax, so a plain bill is 210.00. */
class CouponNcTipApiTest extends TenantApiBase {
  @Autowired OverrideService override;
  record Fx(Acct a, UUID item) {}

  Fx fixture() throws Exception {
    var a = register();
    var tax = id(post(a, "/api/v1/tax-profiles", Map.of("name", "T5", "components", List.of(Map.of("name", "CGST", "ratePercent", "2.5"), Map.of("name", "SGST", "ratePercent", "2.5")))).andExpect(status().isCreated()));
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Mains")).andExpect(status().isCreated()));
    var item = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Thali", "basePrice", "200.00")).andExpect(status().isCreated()));
    jdbc.update("update menu_items set tax_profile_id=? where id=?", tax, item);
    jdbc.update("update outlets set prices_include_tax=false, round_off_mode='NONE', service_charge_percent=0, cashier_discount_limit_percent=5 where id=?", a.outlet());
    return new Fx(a, item);
  }
  UUID order(Fx f, String type) throws Exception {
    var o = id(post(f.a(), "/api/v1/orders", Map.of("outletId", f.a().outlet(), "orderType", type)).andExpect(status().isCreated()));
    post(f.a(), "/api/v1/orders/" + o + "/items", Map.of("menuItemId", f.item(), "quantity", "1")).andExpect(status().isCreated());
    return o;
  }
  UUID order(Fx f) throws Exception { return order(f, "TAKEAWAY"); }
  ResultActions bill(Acct who, UUID order, Map<String, Object> body) throws Exception { return post(who, "/api/v1/orders/" + order + "/bills", body); }
  Map<String, Object> coupon(String code, String type, String value) { var m = new HashMap<String, Object>(); m.put("code", code); m.put("discountType", type); m.put("value", value); return m; }
  UUID makeCoupon(Acct a, Map<String, Object> m) throws Exception { return id(post(a, "/api/v1/coupons", m).andExpect(status().isCreated())); }
  Map<String, Object> withCoupon(String code) { var m = new HashMap<String, Object>(); m.put("couponCode", code); return m; }
  void voidBill(Acct a, String billId) throws Exception { post(a, "/api/v1/bills/" + billId + "/void", Map.of("reason", "Entered by mistake")).andExpect(status().isOk()); }
  String refuse(Acct a, UUID order, Map<String, Object> body, String code) throws Exception { post(a, "/api/v1/orders/" + order + "/bills/preview", body).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value(code)); return code; }
  ResultActions put(Acct a, String url, Object body) throws Exception {
    return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(url).header("Authorization", "Bearer " + a.token()).contentType("application/json").content(json(body)));
  }
  /** The outlet's business day of the orders just made (not the calendar date: the day can start after midnight). */
  String businessDate(Acct a) { return jdbc.queryForObject("select max(business_date)::text from orders where outlet_id=?", String.class, a.outlet()); }
  ZoneId zone(Acct a) { return ZoneId.of(jdbc.queryForObject("select timezone from outlets where id=?", String.class, a.outlet())); }

  // ---------- coupons ----------
  @Test void percentCouponIsCappedStoredAndReleasedWhenTheBillIsVoided() throws Exception {
    var f = fixture(); var a = f.a();
    var m = coupon("diwali10", "PERCENT", "10"); m.put("maxDiscount", "15");
    var cid = makeCoupon(a, m);
    var o = order(f);
    post(a, "/api/v1/orders/" + o + "/bills/preview", withCoupon("DIWALI10")).andExpect(status().isOk()).andExpect(jsonPath("$.discountTotal").value("15.00")).andExpect(jsonPath("$.couponCode").value("diwali10"))
        .andExpect(jsonPath("$.grandTotal").value("194.26"));
    assertEquals(0, jdbc.queryForObject("select count(*) from coupon_redemptions where coupon_id=?", Integer.class, cid));   // a preview uses nothing up
    var b = body(bill(a, o, withCoupon("Diwali10")).andExpect(status().isCreated()).andExpect(jsonPath("$.couponCode").value("diwali10")).andExpect(jsonPath("$.discountTotal").value("15.00")).andReturn());
    assertEquals("ACTIVE", jdbc.queryForObject("select status from coupon_redemptions where bill_id=?", String.class, UUID.fromString(b.get("id").asText())));
    get(a, "/api/v1/coupons/" + cid).andExpect(jsonPath("$.used").value(1));
    voidBill(a, b.get("id").asText());
    assertEquals("RELEASED", jdbc.queryForObject("select status from coupon_redemptions where bill_id=?", String.class, UUID.fromString(b.get("id").asText())));
    get(a, "/api/v1/coupons/" + cid).andExpect(jsonPath("$.used").value(0));
    assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='COUPON_REDEEMED'", Integer.class, a.tenant()));
  }
  @Test void amountCouponNeverExceedsTheBill() throws Exception {
    var f = fixture(); var a = f.a(); makeCoupon(a, coupon("BIG500", "AMOUNT", "500"));
    var o = order(f);
    post(a, "/api/v1/orders/" + o + "/bills/preview", withCoupon("BIG500")).andExpect(status().isOk()).andExpect(jsonPath("$.discountTotal").value("200.00")).andExpect(jsonPath("$.grandTotal").value("0.00"));
  }
  @Test void everyRefusalSaysWhy() throws Exception {
    var f = fixture(); var a = f.a(); var o = order(f);
    refuse(a, o, withCoupon("NOPE"), "COUPON_NOT_FOUND");
    var min = coupon("MIN500", "AMOUNT", "50"); min.put("minBill", "500"); makeCoupon(a, min); refuse(a, o, withCoupon("MIN500"), "COUPON_MIN_BILL");
    var off = coupon("OFF", "AMOUNT", "50"); var offId = makeCoupon(a, off); post(a, "/api/v1/coupons/" + offId + "/active", Map.of("active", false)).andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
    refuse(a, o, withCoupon("OFF"), "COUPON_INACTIVE");
    var old = coupon("OLD", "AMOUNT", "50"); old.put("validFrom", Instant.now().minus(10, ChronoUnit.DAYS).toString()); old.put("validTo", Instant.now().minus(1, ChronoUnit.DAYS).toString()); makeCoupon(a, old);
    refuse(a, o, withCoupon("OLD"), "COUPON_EXPIRED");
    var soon = coupon("SOON", "AMOUNT", "50"); soon.put("validFrom", Instant.now().plus(1, ChronoUnit.DAYS).toString()); makeCoupon(a, soon); refuse(a, o, withCoupon("SOON"), "COUPON_NOT_YET_VALID");
    int today = LocalDate.now(zone(a)).getDayOfWeek().getValue(); int other = today == 7 ? 1 : today + 1;
    var wd = coupon("OTHERDAY", "AMOUNT", "50"); wd.put("weekdays", List.of(other)); makeCoupon(a, wd); refuse(a, o, withCoupon("OTHERDAY"), "COUPON_WEEKDAY");
    var dine = coupon("DINEONLY", "AMOUNT", "50"); dine.put("orderTypes", List.of("DINE_IN")); makeCoupon(a, dine); refuse(a, o, withCoupon("DINEONLY"), "COUPON_ORDER_TYPE");
    makeCoupon(a, coupon("PLAIN", "AMOUNT", "20"));
    var both = withCoupon("PLAIN"); both.put("discountType", "AMOUNT"); both.put("discountValue", "5"); both.put("discountReason", "Regular guest"); refuse(a, o, both, "COUPON_NOT_STACKABLE");
    var nc = withCoupon("PLAIN"); nc.put("complimentary", true); nc.put("ncReasonCode", "STAFF_MEAL"); refuse(a, o, nc, "COUPON_NC_BILL");
    var cust = coupon("ONEEACH", "AMOUNT", "20"); cust.put("usageLimitPerCustomer", 1); makeCoupon(a, cust); refuse(a, o, withCoupon("ONEEACH"), "COUPON_CUSTOMER_REQUIRED");
    assertEquals(0, jdbc.queryForObject("select count(*) from bills where tenant_id=?", Integer.class, a.tenant()));
  }
  @Test void usageLimitsHoldAndAVoidGivesTheUseBack() throws Exception {
    var f = fixture(); var a = f.a();
    var one = coupon("ONCE", "AMOUNT", "20"); one.put("usageLimitTotal", 1); makeCoupon(a, one);
    var first = body(bill(a, order(f), withCoupon("ONCE")).andExpect(status().isCreated()).andReturn());
    var o2 = order(f); refuse(a, o2, withCoupon("ONCE"), "COUPON_LIMIT_TOTAL");
    bill(a, o2, withCoupon("ONCE")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("COUPON_LIMIT_TOTAL"));
    assertEquals(0, jdbc.queryForObject("select count(*) from bills where order_id=?", Integer.class, o2));
    voidBill(a, first.get("id").asText());
    bill(a, o2, withCoupon("ONCE")).andExpect(status().isCreated());
    var day = coupon("DAILY", "AMOUNT", "10"); day.put("usageLimitPerDay", 1); makeCoupon(a, day);
    bill(a, order(f), withCoupon("DAILY")).andExpect(status().isCreated());
    refuse(a, order(f), withCoupon("DAILY"), "COUPON_LIMIT_DAY");
    var per = coupon("GUESTONCE", "AMOUNT", "10"); per.put("usageLimitPerCustomer", 1); makeCoupon(a, per);
    var withPhone = withCoupon("GUESTONCE"); withPhone.put("customerPhone", "98765 43210"); withPhone.put("customerName", "Asha");
    bill(a, order(f), withPhone).andExpect(status().isCreated());
    assertEquals(1, jdbc.queryForObject("select count(*) from customers where tenant_id=? and phone='+919876543210'", Integer.class, a.tenant()));
    var again = withCoupon("GUESTONCE"); again.put("customerPhone", "+91 9876543210");        // the same guest, typed another way
    refuse(a, order(f), again, "COUPON_LIMIT_CUSTOMER");
    var other = withCoupon("GUESTONCE"); other.put("customerPhone", "9123456780");
    bill(a, order(f), other).andExpect(status().isCreated());
  }
  @Test void wrongCodesAreSlowedDownButRightOnesAreNot() throws Exception {
    var f = fixture(); var a = f.a(); makeCoupon(a, coupon("RIGHT", "AMOUNT", "10")); var o = order(f);
    for (int i = 0; i < 12; i++) post(a, "/api/v1/orders/" + o + "/bills/preview", withCoupon("RIGHT")).andExpect(status().isOk());   // right codes never count
    for (int i = 0; i < 10; i++) post(a, "/api/v1/orders/" + o + "/bills/preview", withCoupon("WRONG" + i)).andExpect(status().isUnprocessableEntity());
    post(a, "/api/v1/orders/" + o + "/bills/preview", withCoupon("WRONG11")).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("TOO_MANY_ATTEMPTS"));
    post(a, "/api/v1/orders/" + o + "/bills/preview", withCoupon("RIGHT")).andExpect(status().isTooManyRequests());   // the pause covers this user for a minute
    var other = staff(a, "MANAGER"); post(other, "/api/v1/orders/" + o + "/bills/preview", withCoupon("RIGHT")).andExpect(status().isOk());
  }
  @Test void settingUpCouponsIsForOwnersAndManagersAndChecksTheForm() throws Exception {
    var f = fixture(); var a = f.a(); var cashier = staff(a, "CASHIER"); var manager = staff(a, "MANAGER");
    post(cashier, "/api/v1/coupons", coupon("CASHIERS", "AMOUNT", "5")).andExpect(status().isForbidden());
    get(cashier, "/api/v1/coupons").andExpect(status().isForbidden());
    var id = id(post(manager, "/api/v1/coupons", coupon("Spring-5", "PERCENT", "5")).andExpect(status().isCreated()).andExpect(jsonPath("$.weekdays", hasSize(7))).andExpect(jsonPath("$.orderTypes", hasSize(3))).andExpect(jsonPath("$.active").value(true)));
    post(a, "/api/v1/coupons", coupon("SPRING-5", "AMOUNT", "5")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COUPON_CODE_IN_USE"));
    post(a, "/api/v1/coupons", coupon("ab", "AMOUNT", "5")).andExpect(status().isUnprocessableEntity());
    post(a, "/api/v1/coupons", coupon("BAD CODE", "AMOUNT", "5")).andExpect(status().isUnprocessableEntity());
    post(a, "/api/v1/coupons", coupon("OVER100", "PERCENT", "101")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("COUPON_VALUE_INVALID"));
    post(a, "/api/v1/coupons", coupon("ZERO", "AMOUNT", "0")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("COUPON_VALUE_INVALID"));
    var capAmount = coupon("CAPAMT", "AMOUNT", "5"); capAmount.put("maxDiscount", "3"); post(a, "/api/v1/coupons", capAmount).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("COUPON_MAX_INVALID"));
    var dates = coupon("BACKWARDS", "AMOUNT", "5"); dates.put("validFrom", "2026-12-10T00:00:00Z"); dates.put("validTo", "2026-12-01T00:00:00Z"); post(a, "/api/v1/coupons", dates).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("COUPON_DATES_INVALID"));
    var badDay = coupon("BADDAY", "AMOUNT", "5"); badDay.put("weekdays", List.of(8)); post(a, "/api/v1/coupons", badDay).andExpect(status().isUnprocessableEntity());
    var badType = coupon("BADTYPE", "AMOUNT", "5"); badType.put("orderTypes", List.of("DRIVE_THRU")); post(a, "/api/v1/coupons", badType).andExpect(status().isUnprocessableEntity());
    var badOutlet = coupon("NOOUTLET", "AMOUNT", "5"); badOutlet.put("outletId", UUID.randomUUID()); post(a, "/api/v1/coupons", badOutlet).andExpect(status().isNotFound());
    var edit = coupon("spring-5", "PERCENT", "8"); edit.put("description", "Spring offer");
    put(a, "/api/v1/coupons/" + id, edit).andExpect(status().isOk()).andExpect(jsonPath("$.value").value("8.00")).andExpect(jsonPath("$.description").value("Spring offer"));
    put(a, "/api/v1/coupons/" + id, coupon("OTHERNAME", "PERCENT", "8")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("COUPON_CODE_LOCKED"));
    get(a, "/api/v1/coupons").andExpect(jsonPath("$", hasSize(1)));
    get(a, "/api/v1/coupons/" + UUID.randomUUID()).andExpect(status().isNotFound());
    assertEquals(2, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action in ('COUPON_CREATED','COUPON_UPDATED')", Integer.class, a.tenant()));
    // another restaurant never sees or uses it
    var other = fixture(); get(other.a(), "/api/v1/coupons/" + id).andExpect(status().isNotFound());
    refuse(other.a(), order(other), withCoupon("SPRING-5"), "COUPON_NOT_FOUND");
  }

  // ---------- complimentary (NC) bills ----------
  Map<String, Object> nc(String reason) { var m = new HashMap<String, Object>(); m.put("complimentary", true); if (reason != null) m.put("ncReasonCode", reason); return m; }

  @Test void ownerCanGiveABillAwayAndItIsPaidAtOnceWithNoMoney() throws Exception {
    var f = fixture(); var a = f.a(); var o = order(f);
    jdbc.update("update outlets set service_charge_percent=10 where id=?", a.outlet());     // free means free: no service charge either
    var b = body(bill(a, o, nc("STAFF_MEAL")).andExpect(status().isCreated()).andExpect(jsonPath("$.complimentary").value(true)).andExpect(jsonPath("$.ncReasonCode").value("STAFF_MEAL")).andExpect(jsonPath("$.status").value("PAID"))
        .andExpect(jsonPath("$.grandTotal").value("0.00")).andExpect(jsonPath("$.taxTotal").value("0.00")).andExpect(jsonPath("$.serviceChargeTotal").value("0.00")).andExpect(jsonPath("$.remaining").value("0.00"))
        .andExpect(jsonPath("$.ncTaxLiability").value("0.00")).andReturn());
    var bid = UUID.fromString(b.get("id").asText());
    assertEquals(0, jdbc.queryForObject("select count(*) from payments where bill_id=?", Integer.class, bid));
    assertEquals("PAID", jdbc.queryForObject("select status from orders where id=?", String.class, o));
    assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='NC_BILL_CREATED'", Integer.class, a.tenant()));
    post(a, "/api/v1/bills/" + bid + "/payments", Map.of("method", "CASH", "amount", "1.00")).andExpect(status().isConflict());
  }
  @Test void ncTaxLiabilityFollowsTheOutletSetting() throws Exception {
    var f = fixture(); var a = f.a();
    post(a, "/api/v1/orders/" + order(f) + "/bills/preview", nc("MARKETING")).andExpect(status().isOk()).andExpect(jsonPath("$.ncTaxLiability").value("0.00")).andExpect(jsonPath("$.complimentary").value(true));
    jdbc.update("update outlets set nc_tax_mode='TAX_ON_LIST_PRICE' where id=?", a.outlet());
    bill(a, order(f), nc("MARKETING")).andExpect(status().isCreated()).andExpect(jsonPath("$.ncTaxLiability").value("10.00")).andExpect(jsonPath("$.grandTotal").value("0.00")).andExpect(jsonPath("$.taxTotal").value("0.00"));
  }
  @Test void ncNeedsAnActiveReasonAndCannotMixWithDiscountsOrCoupons() throws Exception {
    var f = fixture(); var a = f.a(); var o = order(f); makeCoupon(a, coupon("PLAIN", "AMOUNT", "20"));
    refuse(a, o, nc(null), "NC_REASON_REQUIRED");
    refuse(a, o, nc("  "), "NC_REASON_REQUIRED");
    refuse(a, o, nc("MADE_UP"), "REASON_INVALID");
    var d = nc("STAFF_MEAL"); d.put("discountType", "PERCENT"); d.put("discountValue", "10"); d.put("discountReason", "x"); refuse(a, o, d, "NC_NO_DISCOUNT");
    var c = nc("STAFF_MEAL"); c.put("couponCode", "PLAIN"); refuse(a, o, c, "COUPON_NC_BILL");
    var reasons = body(get(a, "/api/v1/reason-codes?kind=NC").andReturn());
    var code = reasons.get(0).get("code").asText();
    put(a, "/api/v1/reason-codes/" + reasons.get(0).get("id").asText(), Map.of("active", false)).andExpect(status().isOk());
    refuse(a, o, nc(code), "REASON_INVALID");                                               // switched off by the owner: no longer allowed
    assertEquals(0, jdbc.queryForObject("select count(*) from bills where order_id=?", Integer.class, o));
  }
  @Test void aCashierNeedsAManagersPinToGiveABillAway() throws Exception {
    var f = fixture(); var a = f.a(); var cashier = staff(a, "CASHIER"); override.setPin(a.tenant(), a.user(), "4821"); var o = order(f);
    bill(cashier, o, nc("OWNER_GUEST")).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("OVERRIDE_REQUIRED"));
    assertEquals(0, jdbc.queryForObject("select count(*) from bills where order_id=?", Integer.class, o));
    var tok = body(post(cashier, "/api/v1/auth/override", Map.of("outletId", a.outlet(), "pin", "4821")).andReturn()).get("overrideToken").asText();
    mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/orders/" + o + "/bills").header("Authorization", "Bearer " + cashier.token()).header("X-Override-Token", tok).header("Idempotency-Key", "nc-" + UUID.randomUUID())
        .contentType("application/json").content(json(nc("OWNER_GUEST")))).andExpect(status().isCreated()).andExpect(jsonPath("$.complimentary").value(true));
    var manager = staff(a, "MANAGER"); bill(manager, order(f), nc("OWNER_GUEST")).andExpect(status().isCreated());       // a manager needs no PIN
  }
  @Test void aManagerCanVoidAFreeBillAndTheReportsKeepFreeBillsApartFromSales() throws Exception {
    var f = fixture(); var a = f.a(); var manager = staff(a, "MANAGER");
    var free = body(bill(a, order(f), nc("STAFF_MEAL")).andExpect(status().isCreated()).andReturn());
    var paid = body(bill(a, order(f), Map.of()).andExpect(status().isCreated()).andReturn());
    post(a, "/api/v1/bills/" + paid.get("id").asText() + "/payments", Map.of("method", "CASH", "amount", "210.00")).andExpect(status().isCreated());
    var d = businessDate(a);
    get(a, "/api/v1/reports/daily-sales?outletId=" + a.outlet() + "&date=" + d).andExpect(status().isOk()).andExpect(jsonPath("$.sales.subtotal").value("200.00")).andExpect(jsonPath("$.sales.discounts").value("0.00"))
        .andExpect(jsonPath("$.bills.count").value(2)).andExpect(jsonPath("$.extras.ncBills").value(1)).andExpect(jsonPath("$.extras.ncListValue").value("200.00")).andExpect(jsonPath("$.extras.ncByReason[0].reason").value("STAFF_MEAL"))
        .andExpect(jsonPath("$.extras.tipsTotal").value("0.00"));
    get(a, "/api/v1/reports/discounts?outletId=" + a.outlet() + "&from=" + d + "&to=" + d).andExpect(jsonPath("$", hasSize(0)));
    post(manager, "/api/v1/bills/" + free.get("id").asText() + "/void", Map.of("reason", "Wrong table")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("VOID"));
    post(manager, "/api/v1/bills/" + paid.get("id").asText() + "/void", Map.of("reason", "Wrong table")).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("OWNER_ONLY"));   // real money: owner only, as before
  }

  // ---------- tips ----------
  Map<String, Object> cash(String amount, String tendered, String tip) { var m = new HashMap<String, Object>(); m.put("method", "CASH"); m.put("amount", amount); if (tendered != null) m.put("tenderedAmount", tendered); if (tip != null) m.put("tipAmount", tip); return m; }

  @Test void aTipSitsOutsideTheBillAndTheCashGivenCoversBoth() throws Exception {
    var f = fixture(); var a = f.a(); var b = id(bill(a, order(f), Map.of()).andExpect(status().isCreated()));
    post(a, "/api/v1/bills/" + b + "/payments", cash("210.00", "220.00", "20.00")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("TENDERED_TOO_LOW"));
    var tipStaff = staff(a, "CAPTAIN");
    var m = cash("210.00", "250.00", "20.00"); m.put("tipStaffId", tipStaff.user());
    post(a, "/api/v1/bills/" + b + "/payments", m).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PAID")).andExpect(jsonPath("$.grandTotal").value("210.00")).andExpect(jsonPath("$.amountPaid").value("210.00"))
        .andExpect(jsonPath("$.tipTotal").value("20.00")).andExpect(jsonPath("$.payments[0].tipAmount").value("20.00")).andExpect(jsonPath("$.payments[0].changeAmount").value("20.00")).andExpect(jsonPath("$.payments[0].tipStaffName").value("Staff CAPTAIN"));
    get(a, "/api/v1/reports/daily-sales?outletId=" + a.outlet() + "&date=" + businessDate(a)).andExpect(jsonPath("$.extras.tipsTotal").value("20.00")).andExpect(jsonPath("$.extras.tipsCash").value("20.00")).andExpect(jsonPath("$.collected").value("210.00"));
  }
  @Test void tipRulesAreChecked() throws Exception {
    var f = fixture(); var a = f.a(); var b = id(bill(a, order(f), Map.of()).andExpect(status().isCreated()));
    var neg = cash("100.00", null, "-5"); post(a, "/api/v1/bills/" + b + "/payments", neg).andExpect(status().isUnprocessableEntity());
    var three = cash("100.00", null, "5.123"); post(a, "/api/v1/bills/" + b + "/payments", three).andExpect(status().isUnprocessableEntity());
    var ghost = cash("100.00", null, "5.00"); ghost.put("tipStaffId", UUID.randomUUID()); post(a, "/api/v1/bills/" + b + "/payments", ghost).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("TIP_STAFF_INVALID"));
    var lonely = cash("100.00", null, null); lonely.put("tipStaffId", a.user()); post(a, "/api/v1/bills/" + b + "/payments", lonely).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("TIP_STAFF_INVALID"));
    var gone = staff(a, "CAPTAIN"); jdbc.update("update users set status='DISABLED' where id=?", gone.user());
    var off = cash("100.00", null, "5.00"); off.put("tipStaffId", gone.user()); post(a, "/api/v1/bills/" + b + "/payments", off).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("TIP_STAFF_INVALID"));
    jdbc.update("update outlets set tips_enabled=false where id=?", a.outlet());
    post(a, "/api/v1/bills/" + b + "/payments", cash("100.00", null, "5.00")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("TIPS_DISABLED"));
    post(a, "/api/v1/bills/" + b + "/payments", cash("100.00", null, "0")).andExpect(status().isCreated());                  // a zero tip is simply no tip
    assertEquals(1, jdbc.queryForObject("select count(*) from payments where bill_id=?", Integer.class, b));
    assertEquals(0, jdbc.queryForObject("select count(*) from payments where bill_id=? and tip_amount>0", Integer.class, b));
  }
  @Test void cashTipsGoIntoTheDrawerAndAUpiTipRidesOnTheQr() throws Exception {
    var f = fixture(); var a = f.a(); var cashier = staff(a, "CASHIER");
    var shift = id(post(cashier, "/api/v1/shifts", Map.of("outletId", a.outlet(), "openingFloat", "100.00")).andExpect(status().isCreated()));
    var b = id(bill(cashier, order(f), Map.of()).andExpect(status().isCreated()));
    post(cashier, "/api/v1/bills/" + b + "/payments", cash("100.00", "130.00", "30.00")).andExpect(status().isCreated());
    // 100 float + 100 bill part + 30 tip kept in cash = 230
    get(a, "/api/v1/shifts/" + shift).andExpect(jsonPath("$.expectedCash").value("230.00"));
    post(a, "/api/v1/payment-accounts", Map.of("outletId", a.outlet(), "label", "Counter", "vpa", "shop@upi", "payeeName", "Shop Name")).andExpect(status().isCreated());
    var q = post(cashier, "/api/v1/bills/" + b + "/upi-qr", Map.of("tipAmount", "15.00")).andExpect(status().isCreated()).andExpect(jsonPath("$.amount").value("110.00")).andExpect(jsonPath("$.tipAmount").value("15.00")).andExpect(jsonPath("$.qrAmount").value("125.00"));
    var pid = body(q.andReturn()).get("paymentId").asText();
    assertTrue(body(q.andReturn()).get("qrPayload").asText().contains("am=125.00"));
    post(cashier, "/api/v1/payments/" + pid + "/confirm", Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PAID")).andExpect(jsonPath("$.tipTotal").value("45.00"));
    get(a, "/api/v1/shifts/" + shift).andExpect(jsonPath("$.expectedCash").value("230.00"));                                  // the UPI tip is not cash in the drawer
    post(cashier, "/api/v1/bills/" + b + "/upi-qr", Map.of("tipAmount", "-1")).andExpect(status().isUnprocessableEntity());
  }
}
