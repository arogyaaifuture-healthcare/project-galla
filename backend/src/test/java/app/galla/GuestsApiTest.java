package app.galla;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** PR A: customers, account (credit), loyalty points, reservations and the takeaway token board. */
class GuestsApiTest extends TenantApiBase {
  record Fx(Acct a, UUID item) {}

  ResultActions put(Acct a, String url, Object body) throws Exception {
    return mvc.perform(MockMvcRequestBuilders.put(url).header("Authorization", "Bearer " + a.token()).contentType("application/json").content(json(body)));
  }
  Fx fixture() throws Exception {
    var a = register();
    jdbc.update("update outlets set prices_include_tax=false, round_off_mode='NONE', service_charge_percent=0 where id=?", a.outlet());
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Mains")).andExpect(status().isCreated()));
    var item = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Thali", "basePrice", "200.00")).andExpect(status().isCreated()));
    return new Fx(a, item);
  }
  UUID customer(Acct a, String phone, String limit) throws Exception {
    return id(post(a, "/api/v1/customers", Map.of("name", "Asha Rao", "phone", phone, "creditLimit", limit)).andExpect(status().isOk()));
  }
  UUID order(Fx f, UUID customer, String qty) throws Exception {
    var o = id(post(f.a(), "/api/v1/orders", Map.of("outletId", f.a().outlet(), "orderType", "TAKEAWAY")).andExpect(status().isCreated()));
    post(f.a(), "/api/v1/orders/" + o + "/items", Map.of("menuItemId", f.item(), "quantity", qty)).andExpect(status().isCreated());
    if (customer != null) {
      var m = new HashMap<String, Object>(); m.put("customerId", customer);
      put(f.a(), "/api/v1/orders/" + o + "/customer", m).andExpect(status().isOk());
    }
    return o;
  }
  UUID bill(Acct a, UUID order) throws Exception { return id(post(a, "/api/v1/orders/" + order + "/bills", Map.of()).andExpect(status().isCreated())); }
  BigDecimal total(UUID bill) { return jdbc.queryForObject("select grand_total from bills where id=?", BigDecimal.class, bill); }
  ResultActions pay(Acct a, UUID bill, String method, String amount) throws Exception { return post(a, "/api/v1/bills/" + bill + "/payments", Map.of("method", method, "amount", amount)); }
  void payCash(Acct a, UUID bill) throws Exception { pay(a, bill, "CASH", total(bill).toPlainString()).andExpect(status().isCreated()); }
  void loyalty(Acct a, boolean on) throws Exception {
    put(a, "/api/v1/loyalty", Map.of("enabled", on, "spendPerPoint", "10", "earnOn", "GRAND_TOTAL", "rupeesPerPoint", "1", "minRedeemPoints", 5, "maxRedeemPercent", "50", "expiryDays", 90)).andExpect(status().isOk());
  }
  BigDecimal balance(UUID c) { return jdbc.queryForObject("select coalesce(sum(amount),0) from customer_ledger where customer_id=?", BigDecimal.class, c); }
  int points(UUID c) { return jdbc.queryForObject("select coalesce(sum(points),0) from loyalty_ledger where customer_id=?", Integer.class, c); }

  @Test void customersAreCreatedSearchedAndPhonesStayUnique() throws Exception {
    var f = fixture(); var a = f.a();
    var c = customer(a, "+91 98765-43210", "0");
    get(a, "/api/v1/customers/" + c).andExpect(status().isOk()).andExpect(jsonPath("$.customer.phone").value("+919876543210")).andExpect(jsonPath("$.customer.balance").value(0));
    post(a, "/api/v1/customers", Map.of("name", "Other", "phone", "+919876543210")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PHONE_EXISTS"));
    post(a, "/api/v1/customers", Map.of("name", "Bad", "phone", "abc")).andExpect(status().isUnprocessableEntity());
    get(a, "/api/v1/customers?q=5432").andExpect(jsonPath("$.length()").value(1));
    get(a, "/api/v1/customers?q=zzz").andExpect(jsonPath("$.length()").value(0));
    var other = register();
    get(other, "/api/v1/customers/" + c).andExpect(status().isNotFound());
    get(other, "/api/v1/customers").andExpect(jsonPath("$.length()").value(0));
  }

  @Test void onAccountNeedsACustomerAndRespectsTheLimitAndDuesAreSettled() throws Exception {
    var f = fixture(); var a = f.a();
    var noCust = bill(a, order(f, null, "1"));
    pay(a, noCust, "ON_ACCOUNT", total(noCust).toPlainString()).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("CUSTOMER_REQUIRED"));
    var c = customer(a, "9876500001", "0");
    var b1 = bill(a, order(f, c, "1")); var due = total(b1);
    pay(a, b1, "ON_ACCOUNT", due.toPlainString()).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("CREDIT_LIMIT_EXCEEDED"));
    put(a, "/api/v1/customers/" + c, Map.of("name", "Asha Rao", "phone", "9876500001", "creditLimit", "1000")).andExpect(status().isOk());
    pay(a, b1, "ON_ACCOUNT", due.toPlainString()).andExpect(status().isCreated());
    assertEquals(0, due.compareTo(balance(c)));
    assertEquals("PAID", jdbc.queryForObject("select status from bills where id=?", String.class, b1));
    get(a, "/api/v1/customers/" + c).andExpect(jsonPath("$.ledger[0].type").value("CHARGE")).andExpect(jsonPath("$.customer.balance").value(due.doubleValue()));
    get(a, "/api/v1/customers?owing=true").andExpect(jsonPath("$.length()").value(1));
    post(a, "/api/v1/customers/" + c + "/settle", Map.of("outletId", a.outlet(), "amount", "50", "method", "CASH")).andExpect(status().isOk());
    assertEquals(0, due.subtract(new BigDecimal("50")).compareTo(balance(c)));
    post(a, "/api/v1/customers/" + c + "/settle", Map.of("outletId", a.outlet(), "amount", "99999", "method", "CASH")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("MORE_THAN_DUE"));
    post(a, "/api/v1/customers/" + c + "/adjust", Map.of("outletId", a.outlet(), "amount", "-10", "reason", "Goodwill")).andExpect(status().isOk());
    post(a, "/api/v1/customers/" + c + "/adjust", Map.of("outletId", a.outlet(), "amount", "-10", "reason", "no")).andExpect(status().isUnprocessableEntity());
    assertEquals(0, due.subtract(new BigDecimal("60")).compareTo(balance(c)));
    assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='CUSTOMER_DUES_PAID'", Integer.class, a.tenant()));
  }

  @Test void voidingAnOnAccountBillClearsWhatWasOwedForIt() throws Exception {
    var f = fixture(); var a = f.a();
    var c = customer(a, "9876500002", "5000");
    var b = bill(a, order(f, c, "2"));
    pay(a, b, "ON_ACCOUNT", total(b).toPlainString()).andExpect(status().isCreated());
    assertTrue(balance(c).signum() > 0);
    post(a, "/api/v1/bills/" + b + "/void", Map.of("reason", "Wrong table")).andExpect(status().isOk());
    assertEquals(0, balance(c).signum());
  }

  @Test void pointsAreEarnedRedeemedWithinTheCapAndTakenBackOnVoid() throws Exception {
    var f = fixture(); var a = f.a();
    loyalty(a, true);
    var c = customer(a, "9876500003", "0");
    var b1 = bill(a, order(f, c, "3")); payCash(a, b1);
    int earned = total(b1).divide(BigDecimal.TEN, 0, java.math.RoundingMode.DOWN).intValue();
    assertTrue(earned > 0); assertEquals(earned, points(c));
    assertNotNull(jdbc.queryForObject("select expires_at from loyalty_ledger where bill_id=? and entry_type='EARN'", Object.class, b1));
    var b2 = bill(a, order(f, c, "1")); var t2 = total(b2);
    pay(a, b2, "LOYALTY", t2.toPlainString()).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("ABOVE_MAX_REDEEM"));
    pay(a, b2, "LOYALTY", "1.50").andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("POINTS_NOT_WHOLE"));
    pay(a, b2, "LOYALTY", "2").andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("BELOW_MIN_REDEEM"));
    pay(a, b2, "LOYALTY", "20").andExpect(status().isCreated());
    assertEquals(earned - 20, points(c));
    pay(a, b2, "CASH", t2.subtract(new BigDecimal("20")).toPlainString()).andExpect(status().isCreated());
    int earnedTwo = t2.subtract(new BigDecimal("20")).divide(BigDecimal.TEN, 0, java.math.RoundingMode.DOWN).intValue();
    assertEquals(earned - 20 + earnedTwo, points(c));
    post(a, "/api/v1/bills/" + b2 + "/void", Map.of("reason", "Customer left")).andExpect(status().isOk());
    assertEquals(earned, points(c));
    post(a, "/api/v1/customers/" + c + "/points", Map.of("points", -100000, "reason", "Too many")).andExpect(status().isUnprocessableEntity());
    post(a, "/api/v1/customers/" + c + "/points", Map.of("points", 7, "reason", "Birthday")).andExpect(status().isOk()).andExpect(jsonPath("$.points").value(earned + 7));
  }

  @Test void pointsPastTheirDateCannotBeSpent() throws Exception {
    var f = fixture(); var a = f.a();
    loyalty(a, true);
    var c = customer(a, "9876500004", "0");
    var b1 = bill(a, order(f, c, "3")); payCash(a, b1);
    int earned = points(c);
    jdbc.update("alter table loyalty_ledger disable trigger trg_loyalty_ledger_guard");
    jdbc.update("update loyalty_ledger set expires_at = now() - interval '1 day' where bill_id=?", b1);
    jdbc.update("alter table loyalty_ledger enable trigger trg_loyalty_ledger_guard");
    var b2 = bill(a, order(f, c, "1"));
    pay(a, b2, "LOYALTY", "20").andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("NOT_ENOUGH_POINTS"));
    get(a, "/api/v1/customers/" + c).andExpect(jsonPath("$.customer.points").value(0));
    assertTrue(earned > 0);
  }

  @Test void reservationsRefuseADoubleBookedTableAndFollowTheirStatuses() throws Exception {
    var f = fixture(); var a = f.a();
    var area = id(post(a, "/api/v1/floor/areas", Map.of("outletId", a.outlet(), "name", "Hall")).andExpect(status().isCreated()));
    var table = id(post(a, "/api/v1/floor/tables", Map.of("outletId", a.outlet(), "areaId", area, "name", "T1")).andExpect(status().isCreated()));
    var when = Instant.now().plus(2, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MINUTES);
    var body = new HashMap<String, Object>(Map.of("outletId", a.outlet(), "guestName", "Meera", "guestPhone", "9812345678", "partySize", 4, "tableId", table, "reservedFor", when.toString(), "durationMinutes", 90));
    var r = id(post(a, "/api/v1/reservations", body).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("BOOKED")).andExpect(jsonPath("$.tableName").value("T1")));
    var clash = new HashMap<>(body); clash.put("reservedFor", when.plus(30, ChronoUnit.MINUTES).toString()); clash.put("guestName", "Rohan");
    post(a, "/api/v1/reservations", clash).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TABLE_BOOKED"));
    var later = new HashMap<>(body); later.put("reservedFor", when.plus(90, ChronoUnit.MINUTES).toString()); later.put("guestName", "Rohan");
    post(a, "/api/v1/reservations", later).andExpect(status().isOk());
    post(a, "/api/v1/reservations/" + r + "/confirm", null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"));
    post(a, "/api/v1/reservations/" + r + "/complete", null).andExpect(status().isConflict());
    post(a, "/api/v1/reservations/" + r + "/cancel", Map.of("reason", " ")).andExpect(status().isUnprocessableEntity());
    post(a, "/api/v1/reservations/" + r + "/cancel", Map.of("reason", "Guest called")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED")).andExpect(jsonPath("$.cancelReason").value("Guest called"));
    post(a, "/api/v1/reservations", body).andExpect(status().isOk());
    var day = java.time.LocalDate.ofInstant(when, java.time.ZoneId.of("Asia/Kolkata"));
    var n = jdbc.queryForObject("select count(*) from reservations where tenant_id=?", Integer.class, a.tenant());
    assertEquals(3, n);
    get(a, "/api/v1/reservations?outletId=" + a.outlet() + "&date=" + day).andExpect(status().isOk());
    post(a, "/api/v1/reservations/" + UUID.randomUUID() + "/seat", null).andExpect(status().isNotFound());
  }

  @Test void theTokenBoardShowsTakeawayOrdersPreparingThenReadyThenGone() throws Exception {
    var f = fixture(); var a = f.a();
    var o = order(f, null, "1");
    post(a, "/api/v1/orders/" + o + "/kots", Map.of()).andExpect(status().isCreated());
    get(a, "/api/v1/kitchen/tokens?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].state").value("PREPARING"));
    jdbc.update("update order_items set kitchen_status='READY' where order_id=?", o);
    get(a, "/api/v1/kitchen/tokens?outletId=" + a.outlet()).andExpect(jsonPath("$[0].state").value("READY"));
    jdbc.update("update order_items set kitchen_status='SERVED' where order_id=?", o);
    get(a, "/api/v1/kitchen/tokens?outletId=" + a.outlet()).andExpect(jsonPath("$.length()").value(0));
  }
}
