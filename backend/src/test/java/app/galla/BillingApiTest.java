package app.galla;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import app.galla.override.OverrideService;

class BillingApiTest extends TenantApiBase {
  @Autowired OverrideService override;

  record Fx(Acct a, UUID tax, UUID itemA, UUID itemB, UUID plain, UUID table) {}

  Fx fixture() throws Exception {
    var a = register();
    var tax = id(post(a, "/api/v1/tax-profiles", Map.of("name", "T5", "components", List.of(Map.of("name", "CGST", "ratePercent", "2.5"), Map.of("name", "SGST", "ratePercent", "2.5")))).andExpect(status().isCreated()));
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Mains")).andExpect(status().isCreated()));
    var area = id(post(a, "/api/v1/floor/areas", Map.of("outletId", a.outlet(), "name", "Hall")).andExpect(status().isCreated()));
    var table = id(post(a, "/api/v1/floor/tables", Map.of("outletId", a.outlet(), "areaId", area, "name", "T1")).andExpect(status().isCreated()));
    var itemA = item(a, cat, "Item A", "100.00", tax); var itemB = item(a, cat, "Item B", "150.00", tax); var plain = item(a, cat, "Water", "20.00", null);
    jdbc.update("update outlets set prices_include_tax=false, round_off_mode='NEAREST_1', service_charge_percent=0, cashier_discount_limit_percent=5 where id=?", a.outlet());
    return new Fx(a, tax, itemA, itemB, plain, table);
  }
  UUID item(Acct a, UUID cat, String name, String price, UUID tax) throws Exception {
    var id = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", name, "basePrice", price)).andExpect(status().isCreated()));
    if (tax != null) jdbc.update("update menu_items set tax_profile_id=? where id=?", tax, id);
    return id;
  }
  UUID takeaway(Acct a) throws Exception { return id(post(a, "/api/v1/orders", Map.of("outletId", a.outlet(), "orderType", "TAKEAWAY")).andExpect(status().isCreated())); }
  void add(Acct a, UUID order, UUID item, String qty) throws Exception { post(a, "/api/v1/orders/" + order + "/items", Map.of("menuItemId", item, "quantity", qty)).andExpect(status().isCreated()); }
  UUID v1Order(Fx f) throws Exception { var o = takeaway(f.a()); add(f.a(), o, f.itemA(), "2"); add(f.a(), o, f.itemB(), "1"); return o; }
  String lineId(Acct a, UUID order, int i) throws Exception { return body(get(a, "/api/v1/orders/" + order).andReturn()).at("/items/" + i + "/id").asText(); }
  Map<String, Object> disc10() { return Map.of("discountType", "PERCENT", "discountValue", "10", "discountReason", "Regular guest"); }

  @Test void previewMatchesGoldenVectorV1() throws Exception {
    var f = fixture(); var o = v1Order(f);
    post(f.a(), "/api/v1/orders/" + o + "/bills/preview", disc10()).andExpect(status().isOk()).andExpect(jsonPath("$.subtotal").value("350.00")).andExpect(jsonPath("$.discountTotal").value("35.00"))
        .andExpect(jsonPath("$.taxTotal").value("15.76")).andExpect(jsonPath("$.totalBeforeRoundOff").value("330.76")).andExpect(jsonPath("$.roundOff").value("0.24")).andExpect(jsonPath("$.grandTotal").value("331.00"))
        .andExpect(jsonPath("$.lines", hasSize(2))).andExpect(jsonPath("$.taxSummary", hasSize(2))).andExpect(jsonPath("$.taxSummary[0].name").value("CGST")).andExpect(jsonPath("$.taxSummary[0].amount").value("7.88"));
    assertEquals(0, jdbc.queryForObject("select count(*) from bills where order_id=?", Integer.class, o));     // preview stores nothing
  }
  @Test void generateStoresBillWithNumberAndMovesOrderToBilled() throws Exception {
    var f = fixture(); var o = v1Order(f);
    var year = jdbc.queryForObject("select extract(year from now() at time zone (select timezone from outlets where id=?))::int", Integer.class, f.a().outlet());
    post(f.a(), "/api/v1/orders/" + o + "/bills", disc10()).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("GENERATED")).andExpect(jsonPath("$.grandTotal").value("331.00"))
        .andExpect(jsonPath("$.billNumber", matchesPattern("B-\\d{4}(-\\d{2})?-000001"))).andExpect(jsonPath("$.remaining").value("331.00")).andExpect(jsonPath("$.lines", hasSize(2)))
        .andExpect(jsonPath("$.lines[1].taxes", hasSize(2))).andExpect(jsonPath("$.discountReason").value("Regular guest"));
    get(f.a(), "/api/v1/orders/" + o).andExpect(jsonPath("$.order.status").value("BILLED"));
    get(f.a(), "/api/v1/floor/tables?outletId=" + f.a().outlet()).andExpect(status().isOk());
    post(f.a(), "/api/v1/orders/" + o + "/bills", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NO_ITEMS_TO_BILL"));
    assertNotNull(year);
    var second = takeaway(f.a()); add(f.a(), second, f.plain(), "1");
    post(f.a(), "/api/v1/orders/" + second + "/bills", Map.of()).andExpect(status().isCreated()).andExpect(jsonPath("$.billNumber", endsWith("-000002")));
  }
  @Test void discountRulesAndCashierLimit() throws Exception {
    var f = fixture(); var o = v1Order(f); var cashier = staff(f.a(), "CASHIER");
    override.setPin(f.a().tenant(), f.a().user(), "4821");
    post(cashier, "/api/v1/orders/" + o + "/bills/preview", Map.of("discountType", "PERCENT", "discountValue", "10")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("DISCOUNT_REASON_REQUIRED"));
    post(cashier, "/api/v1/orders/" + o + "/bills/preview", Map.of("discountType", "AMOUNT", "discountValue", "350.01", "discountReason", "x")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("DISCOUNT_EXCEEDS_SUBTOTAL"));
    post(cashier, "/api/v1/orders/" + o + "/bills/preview", Map.of("discountType", "PERCENT", "discountValue", "0", "discountReason", "x")).andExpect(status().isUnprocessableEntity());
    post(cashier, "/api/v1/orders/" + o + "/bills/preview", Map.of("discountType", "PERCENT")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("DISCOUNT_INCOMPLETE"));
    post(cashier, "/api/v1/orders/" + o + "/bills", disc10()).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("OVERRIDE_REQUIRED"));
    assertEquals(0, jdbc.queryForObject("select count(*) from bills where order_id=?", Integer.class, o));
    var tok = body(post(cashier, "/api/v1/auth/override", Map.of("outletId", f.a().outlet(), "pin", "4821")).andReturn()).get("overrideToken").asText();
    mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/orders/" + o + "/bills").header("Authorization", "Bearer " + cashier.token()).header("X-Override-Token", tok).header("Idempotency-Key", "t-" + UUID.randomUUID())
        .contentType("application/json").content(json(disc10()))).andExpect(status().isCreated());
    var o2 = takeaway(f.a()); add(f.a(), o2, f.itemA(), "1");
    post(cashier, "/api/v1/orders/" + o2 + "/bills", Map.of("discountType", "PERCENT", "discountValue", "5", "discountReason", "Loyal")).andExpect(status().isCreated());   // exactly at the limit: allowed
    var o3 = takeaway(f.a()); add(f.a(), o3, f.itemA(), "1");
    post(f.a(), "/api/v1/orders/" + o3 + "/bills", Map.of("discountType", "PERCENT", "discountValue", "50", "discountReason", "Owner call")).andExpect(status().isCreated());   // owner: no limit
  }
  @Test void inclusiveTaxAndServiceChargeFromOutletSettings() throws Exception {
    var f = fixture();
    jdbc.update("update outlets set prices_include_tax=true, service_charge_percent=10, service_charge_tax_profile_id=? where id=?", f.tax(), f.a().outlet());
    var o = takeaway(f.a()); add(f.a(), o, f.plain(), "10");     // 200 untaxed item
    post(f.a(), "/api/v1/orders/" + o + "/bills/preview", Map.of()).andExpect(jsonPath("$.serviceChargeTotal").value("20.00")).andExpect(jsonPath("$.grandTotal").value("220.00")).andExpect(jsonPath("$.lines", hasSize(2)));
    jdbc.update("update outlets set prices_include_tax=false where id=?", f.a().outlet());
    post(f.a(), "/api/v1/orders/" + o + "/bills/preview", Map.of()).andExpect(jsonPath("$.taxTotal").value("1.00")).andExpect(jsonPath("$.grandTotal").value("221.00"));      // golden V5
  }
  @Test void splitByItemsThenPayEachAndOrderBecomesPaid() throws Exception {
    var f = fixture(); var o = v1Order(f);
    var first = lineId(f.a(), o, 0); var second = lineId(f.a(), o, 1);
    var b1 = id(post(f.a(), "/api/v1/orders/" + o + "/bills", Map.of("orderItemIds", List.of(first))).andExpect(status().isCreated()).andExpect(jsonPath("$.grandTotal").value("210.00")).andExpect(jsonPath("$.billNumber", endsWith("-000001"))));
    get(f.a(), "/api/v1/orders/" + o).andExpect(jsonPath("$.order.status").value("OPEN"));        // one line still unbilled
    post(f.a(), "/api/v1/orders/" + o + "/bills", Map.of("orderItemIds", List.of(first))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ITEM_NOT_BILLABLE"));
    var b2 = id(post(f.a(), "/api/v1/orders/" + o + "/bills", Map.of("orderItemIds", List.of(second))).andExpect(status().isCreated()).andExpect(jsonPath("$.billNumber", endsWith("-000002"))));
    get(f.a(), "/api/v1/orders/" + o).andExpect(jsonPath("$.order.status").value("BILLED"));
    get(f.a(), "/api/v1/orders/" + o + "/bills").andExpect(jsonPath("$", hasSize(2)));
    patch(f.a(), "/api/v1/orders/" + o + "/items/" + first, Map.of("quantity", "9")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ITEM_BILLED"));
    post(f.a(), "/api/v1/bills/" + b1 + "/payments", Map.of("method", "CASH", "amount", "210.00")).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PAID"));
    get(f.a(), "/api/v1/orders/" + o).andExpect(jsonPath("$.order.status").value("BILLED"));      // the second bill is still unpaid
    post(f.a(), "/api/v1/bills/" + b2 + "/payments", Map.of("method", "CARD", "amount", "158.00", "reference", "TXN-1")).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PAID"));
    get(f.a(), "/api/v1/orders/" + o).andExpect(jsonPath("$.order.status").value("PAID"));
    post(f.a(), "/api/v1/orders/" + o + "/items", Map.of("menuItemId", f.plain(), "quantity", "1")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORDER_CLOSED"));
  }
  @Test void addingAnItemAfterBillingReopensTheOrder() throws Exception {
    var f = fixture(); var o = takeaway(f.a()); add(f.a(), o, f.plain(), "1");
    post(f.a(), "/api/v1/orders/" + o + "/bills", Map.of()).andExpect(status().isCreated());
    get(f.a(), "/api/v1/orders/" + o).andExpect(jsonPath("$.order.status").value("BILLED"));
    add(f.a(), o, f.itemA(), "1");
    get(f.a(), "/api/v1/orders/" + o).andExpect(jsonPath("$.order.status").value("OPEN"));
    post(f.a(), "/api/v1/orders/" + o + "/bills", Map.of()).andExpect(status().isCreated()).andExpect(jsonPath("$.lines", hasSize(1)));
  }
  @Test void cashChangePartialAndEqualSplitPayments() throws Exception {
    var f = fixture(); var o = v1Order(f);
    var b = id(post(f.a(), "/api/v1/orders/" + o + "/bills", disc10()).andExpect(status().isCreated()));     // 331.00
    var url = "/api/v1/bills/" + b + "/payments";
    post(f.a(), url, Map.of("method", "CASH", "amount", "0")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("AMOUNT_INVALID"));
    post(f.a(), url, Map.of("method", "CASH", "amount", "331.01")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("AMOUNT_EXCEEDS_REMAINING"));
    post(f.a(), url, Map.of("method", "CASH", "amount", "100.00", "tenderedAmount", "50.00")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("TENDERED_TOO_LOW"));
    post(f.a(), url, Map.of("method", "CARD", "amount", "100.00", "tenderedAmount", "100.00")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("TENDERED_CASH_ONLY"));
    post(f.a(), url, Map.of("method", "UPI", "amount", "100.00")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("UPI_USE_QR"));
    post(f.a(), url, Map.of("method", "CASH", "amount", "100.00", "tenderedAmount", "500.00")).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("GENERATED")).andExpect(jsonPath("$.amountPaid").value("100.00"))
        .andExpect(jsonPath("$.remaining").value("231.00")).andExpect(jsonPath("$.payments[0].changeAmount").value("400.00"));
    post(f.a(), url, Map.of("method", "CARD", "amount", "115.50")).andExpect(status().isCreated()).andExpect(jsonPath("$.remaining").value("115.50"));
    post(f.a(), url, Map.of("method", "CASH", "amount", "115.50", "tenderedAmount", "120.00")).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PAID")).andExpect(jsonPath("$.remaining").value("0.00")).andExpect(jsonPath("$.paidAt").isNotEmpty());
    post(f.a(), url, Map.of("method", "CASH", "amount", "1.00")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BILL_ALREADY_PAID"));
  }
  @Test void voidRulesAndOrderGoesBackToOpen() throws Exception {
    var f = fixture(); var o = v1Order(f); var cashier = staff(f.a(), "CASHIER"); override.setPin(f.a().tenant(), f.a().user(), "4821");
    var b = id(post(f.a(), "/api/v1/orders/" + o + "/bills", Map.of()).andExpect(status().isCreated()));
    post(cashier, "/api/v1/bills/" + b + "/void", Map.of("reason", "Wrong table")).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("MANAGER_ONLY"));
    post(f.a(), "/api/v1/bills/" + b + "/void", Map.of("reason", "abc")).andExpect(status().isUnprocessableEntity());
    post(f.a(), "/api/v1/bills/" + b + "/void", Map.of("reason", "Wrong table")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("VOID")).andExpect(jsonPath("$.voidReason").value("Wrong table")).andExpect(jsonPath("$.remaining").value("0.00"));
    get(f.a(), "/api/v1/orders/" + o).andExpect(jsonPath("$.order.status").value("OPEN"));
    post(f.a(), "/api/v1/bills/" + b + "/void", Map.of("reason", "Wrong table")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BILL_ALREADY_VOID"));
    post(f.a(), "/api/v1/bills/" + b + "/payments", Map.of("method", "CASH", "amount", "10")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BILL_VOID"));
    var b2 = id(post(f.a(), "/api/v1/orders/" + o + "/bills", Map.of()).andExpect(status().isCreated()).andExpect(jsonPath("$.billNumber", endsWith("-000002"))));   // the number of a voided bill is never reused
    post(f.a(), "/api/v1/bills/" + b2 + "/payments", Map.of("method", "CASH", "amount", "100")).andExpect(status().isCreated());
    var manager = staff(f.a(), "MANAGER");
    post(manager, "/api/v1/bills/" + b2 + "/void", Map.of("reason", "Customer left")).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("OWNER_ONLY"));
    post(f.a(), "/api/v1/bills/" + b2 + "/void", Map.of("reason", "Sale cancelled")).andExpect(status().isOk());
    assertEquals(1, jdbc.queryForObject("select count(*) from payments where bill_id=? and status='REFUNDED'", Integer.class, b2));
    var b3 = id(post(f.a(), "/api/v1/orders/" + o + "/bills", Map.of()).andExpect(status().isCreated()));
    post(f.a(), "/api/v1/bills/" + b3 + "/payments", Map.of("method", "CASH", "amount", "368.00")).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PAID"));  // 350 + 17.50 tax = 367.50, rounded to 368
  }
  @Test void zeroValueBillIsPaidImmediately() throws Exception {
    var f = fixture(); var o = takeaway(f.a()); add(f.a(), o, f.plain(), "1");
    post(f.a(), "/api/v1/orders/" + o + "/bills", Map.of("discountType", "PERCENT", "discountValue", "100", "discountReason", "Owner guest")).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PAID")).andExpect(jsonPath("$.grandTotal").value("0.00"));
    get(f.a(), "/api/v1/orders/" + o).andExpect(jsonPath("$.order.status").value("PAID"));
  }
  @Test void cannotBillOthersOrCancelledAndKitchenIsShutOut() throws Exception {
    var f = fixture(); var o = takeaway(f.a()); add(f.a(), o, f.plain(), "1"); var other = register(); var kitchen = staff(f.a(), "KITCHEN");
    post(other, "/api/v1/orders/" + o + "/bills", Map.of()).andExpect(status().isNotFound());
    post(kitchen, "/api/v1/orders/" + o + "/bills", Map.of()).andExpect(status().isForbidden());
    post(f.a(), "/api/v1/orders/" + o + "/cancel", Map.of("reason", "Changed mind")).andExpect(status().isOk());
    post(f.a(), "/api/v1/orders/" + o + "/bills", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORDER_CLOSED"));
    get(other, "/api/v1/bills/" + UUID.randomUUID()).andExpect(status().isNotFound());
  }
  @Test void orderWithBillCannotBeCancelledUntilVoided() throws Exception {
    var f = fixture(); var o = takeaway(f.a()); add(f.a(), o, f.plain(), "1");
    var b = id(post(f.a(), "/api/v1/orders/" + o + "/bills", Map.of()).andExpect(status().isCreated()));
    post(f.a(), "/api/v1/orders/" + o + "/cancel", Map.of("reason", "Changed mind")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORDER_HAS_BILL"));
    post(f.a(), "/api/v1/bills/" + b + "/void", Map.of("reason", "Billing error")).andExpect(status().isOk());
    post(f.a(), "/api/v1/orders/" + o + "/cancel", Map.of("reason", "Changed mind")).andExpect(status().isOk());
  }
  @Test void fiscalYearLabels() {
    assertEquals("2026-27", fy(2026, 11, 4)); assertEquals("2025-26", fy(2026, 3, 4)); assertEquals("2026-27", fy(2026, 4, 4)); assertEquals("2026", fy(2026, 12, 1)); assertEquals("2099-00", fy(2099, 5, 4));
  }
  static String fy(int y, int mo, int start) { return app.galla.billing.BillNumbers.fiscalYear(java.time.LocalDate.of(y, mo, 15), start); }

  @Test void hundredParallelBillsGetDistinctConsecutiveNumbers() throws Exception {
    var f = fixture(); var orders = new ArrayList<UUID>();
    for (int i = 0; i < 100; i++) { var o = takeaway(f.a()); add(f.a(), o, f.plain(), "1"); orders.add(o); }
    var pool = Executors.newFixedThreadPool(8); var tasks = new ArrayList<Callable<Integer>>();
    for (var o : orders) tasks.add(() -> mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/orders/" + o + "/bills").header("Authorization", "Bearer " + f.a().token()).header("Idempotency-Key", "p-" + UUID.randomUUID())
        .contentType("application/json").content("{}")).andReturn().getResponse().getStatus());
    var failures = 0;
    for (var r : pool.invokeAll(tasks)) if (r.get() != 201) failures++;
    pool.shutdown();
    assertEquals(0, failures);
    Set<Integer> seqs = new TreeSet<>(jdbc.queryForList("select bill_seq from bills where outlet_id=?", Integer.class, f.a().outlet()));
    assertEquals(100, seqs.size());
    assertEquals(1, ((TreeSet<Integer>) seqs).first()); assertEquals(100, ((TreeSet<Integer>) seqs).last());
    assertEquals(100, jdbc.queryForObject("select count(distinct bill_number) from bills where outlet_id=?", Integer.class, f.a().outlet()));
  }

  @Test void parallelPaymentsNeverOverpayTheBill() throws Exception {
    var f = fixture(); var o = v1Order(f);
    var b = id(post(f.a(), "/api/v1/orders/" + o + "/bills", disc10()).andExpect(status().isCreated()));     // 331.00
    var pool = Executors.newFixedThreadPool(8); var tasks = new ArrayList<Callable<Integer>>();
    for (int i = 0; i < 8; i++) tasks.add(() -> post(f.a(), "/api/v1/bills/" + b + "/payments", Map.of("method", "CARD", "amount", "100.00")).andReturn().getResponse().getStatus());
    int created = 0, rejected = 0;
    for (var r : pool.invokeAll(tasks)) { int st = r.get(); if (st == 201) created++; else if (st == 422 || st == 409) rejected++; }
    pool.shutdown();
    assertEquals(8, created + rejected, "every request is either accepted or cleanly rejected");
    assertEquals(3, created, "331.00 admits exactly three payments of 100.00");
    get(f.a(), "/api/v1/bills/" + b).andExpect(jsonPath("$.amountPaid").value("300.00")).andExpect(jsonPath("$.remaining").value("31.00"));
  }

  private String reports(Fx f, String path) { return "/api/v1/reports/" + path + (path.contains("?") ? "&" : "?") + "outletId=" + f.a().outlet(); }

  @Test void dailySalesReconcilesToTheBills() throws Exception {
    var f = fixture();
    var o1 = v1Order(f); var b1 = id(post(f.a(), "/api/v1/orders/" + o1 + "/bills", disc10()).andExpect(status().isCreated()));          // 331.00 after a 10% discount
    post(f.a(), "/api/v1/bills/" + b1 + "/payments", Map.of("method", "CARD", "amount", "331.00")).andExpect(status().isCreated());
    var o2 = v1Order(f); var r2 = post(f.a(), "/api/v1/orders/" + o2 + "/bills", Map.of()).andExpect(status().isCreated()).andReturn(); String grand2 = body(r2).get("grandTotal").asText();   // left unpaid
    var o3 = v1Order(f); var b3 = id(post(f.a(), "/api/v1/orders/" + o3 + "/bills", Map.of()).andExpect(status().isCreated()));
    post(f.a(), "/api/v1/bills/" + b3 + "/void", Map.of("reason", "Wrong table")).andExpect(status().isOk());                                  // a voided bill is not a sale
    var cancelled = takeaway(f.a()); post(f.a(), "/api/v1/orders/" + cancelled + "/cancel", Map.of("reason", "Guest left")).andReturn();

    var j = body(get(f.a(), reports(f, "daily-sales")).andExpect(status().isOk()).andReturn());
    assertEquals(2, j.get("orders").asInt()); assertEquals(2, j.at("/bills/count").asInt()); assertEquals(1, j.at("/bills/paidCount").asInt()); assertEquals(1, j.at("/bills/unpaidCount").asInt());
    assertEquals(1, j.at("/bills/voidedCount").asInt());
    assertEquals("35.00", j.at("/sales/discounts").asText());
    assertEquals("331.00", j.get("collected").asText()); assertEquals(grand2, j.get("outstanding").asText());
    assertEquals("CARD", j.at("/byPaymentMethod/0/method").asText()); assertEquals("331.00", j.at("/byPaymentMethod/0/amount").asText());
    java.math.BigDecimal byType = java.math.BigDecimal.ZERO; for (var t : j.get("byOrderType")) byType = byType.add(new java.math.BigDecimal(t.get("amount").asText()));
    assertEquals(new java.math.BigDecimal(j.at("/sales/grandTotal").asText()), byType, "order types add up to the sales total");
    assertEquals("Item A", j.at("/topItems/0/name").asText(), "Item A sold 4 (2 + 2) against Item B 2");
    assertEquals(1, j.get("cancelledOrders").asInt());

    get(f.a(), reports(f, "voids")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].reason").value("Wrong table"));
    get(f.a(), reports(f, "discounts")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].amount").value("35.00")).andExpect(jsonPath("$[0].reason").value("Regular guest"));
    get(f.a(), reports(f, "payment-modes")).andExpect(status().isOk()).andExpect(jsonPath("$[0].amount").value("331.00"));
    get(f.a(), reports(f, "item-sales")).andExpect(status().isOk()).andExpect(jsonPath("$[?(@.name=='Item A')].quantity", contains("4")));
    get(f.a(), reports(f, "hourly")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(greaterThanOrEqualTo(1))));
  }

  @Test void reportsAreProtectedValidatedAndScopedToTheRestaurant() throws Exception {
    var f = fixture(); var cashier = staff(f.a(), "CASHIER"); var other = register();
    get(cashier, reports(f, "daily-sales")).andExpect(status().isForbidden());
    mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/reports/daily-sales?outletId=" + f.a().outlet())).andExpect(status().isUnauthorized());
    get(other, reports(f, "daily-sales")).andExpect(status().isNotFound());                                                                    // someone else's outlet
    get(f.a(), reports(f, "daily-sales?date=31-12-2026")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("BAD_DATE"));
    get(f.a(), reports(f, "item-sales?from=2026-12-10&to=2026-12-01")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("BAD_RANGE"));
    get(f.a(), reports(f, "item-sales?from=2024-01-01&to=2026-12-01")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("RANGE_TOO_LONG"));
    get(f.a(), reports(f, "nothing/export")).andExpect(status().isNotFound());
    get(f.a(), reports(f, "daily-sales")).andExpect(status().isOk()).andExpect(jsonPath("$.orders").value(0)).andExpect(jsonPath("$.sales.grandTotal").value("0.00"));   // an empty day is not an error
  }

  @Test void reportsExportAsExcelFriendlyCsv() throws Exception {
    var f = fixture(); var o = v1Order(f); post(f.a(), "/api/v1/orders/" + o + "/bills", Map.of()).andExpect(status().isCreated());
    var res = get(f.a(), reports(f, "item-sales/export")).andExpect(status().isOk()).andExpect(header().string("Content-Disposition", containsString("galla-item-sales.csv"))).andReturn().getResponse();
    String csv = res.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    assertTrue(res.getContentType().startsWith("text/csv")); assertTrue(csv.startsWith("\uFEFFItem,Quantity,Amount\r\n"), csv); assertTrue(csv.contains("Item A,2,"), csv);
    get(f.a(), reports(f, "daily-sales/export")).andExpect(status().isOk());
    get(f.a(), reports(f, "item-sales/export?format=xlsx")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("BAD_FORMAT"));
  }

  // ---- day close (plan 10, 11.7) ----
  @Autowired app.galla.reporting.DayCloseService dayClose;
  private int eodMails(Fx f) { return jdbc.queryForObject("select count(*) from notification_outbox where tenant_id=? and template_code='EOD_SUMMARY'", Integer.class, f.a().tenant()); }
  private Map<String, Object> closeBody(Fx f, String counted, boolean force) { var m = new java.util.HashMap<String, Object>(); m.put("outletId", f.a().outlet()); m.put("countedCash", counted); m.put("openingCash", "2000"); m.put("force", force); return m; }

  @Test void closingTheDayReconcilesCashEmailsTheSummaryAndLocksTheDate() throws Exception {
    var f = fixture(); var owner = f.a(); var manager = staff(owner, "MANAGER"); var cashier = staff(owner, "CASHIER");
    var o = v1Order(f); var bill = id(post(owner, "/api/v1/orders/" + o + "/bills", Map.of()).andExpect(status().isCreated()));
    String total = body(get(owner, "/api/v1/bills/" + bill).andReturn()).get("grandTotal").asText();
    post(owner, "/api/v1/bills/" + bill + "/payments", Map.of("method", "CASH", "amount", total)).andExpect(status().isCreated());
    var running = takeaway(owner); add(owner, running, f.itemA(), "1");

    get(cashier, "/api/v1/day-closing/current?outletId=" + owner.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OPEN")).andExpect(jsonPath("$.readiness.openOrders").value(1))
        .andExpect(jsonPath("$.readiness.openShifts").value(0));
    post(cashier, "/api/v1/day-closing/close", closeBody(f, "100", false)).andExpect(status().isForbidden());
    post(manager, "/api/v1/day-closing/close", closeBody(f, "100", false)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OPEN_ORDERS"));
    post(manager, "/api/v1/day-closing/close", closeBody(f, "100", true)).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORCE_NOT_ALLOWED"));
    assertEquals(0, eodMails(f), "nothing is emailed for a close that did not happen");
    post(owner, "/api/v1/day-closing/close", closeBody(f, "abc", false)).andExpect(status().isUnprocessableEntity());
    post(owner, "/api/v1/day-closing/close", closeBody(f, "-5", false)).andExpect(status().isUnprocessableEntity());
    var future = closeBody(f, "100", true); future.put("businessDate", "2999-01-01"); post(owner, "/api/v1/day-closing/close", future).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("FUTURE_DATE"));
    var badDate = closeBody(f, "100", true); badDate.put("businessDate", "yesterday"); post(owner, "/api/v1/day-closing/close", badDate).andExpect(status().isUnprocessableEntity());
    var other = new java.util.HashMap<>(closeBody(f, "100", true)); other.put("outletId", UUID.randomUUID()); post(owner, "/api/v1/day-closing/close", other).andExpect(status().isNotFound());

    java.math.BigDecimal counted = new java.math.BigDecimal("2000").add(new java.math.BigDecimal(total)).subtract(new java.math.BigDecimal("5"));
    var res = body(post(owner, "/api/v1/day-closing/close", closeBody(f, counted.toPlainString(), true)).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("CLOSED"))
        .andExpect(jsonPath("$.cashVariance").value("-5.00")).andExpect(jsonPath("$.openingCash").value("2000.00")).andExpect(jsonPath("$.emailQueued").value(true)).andReturn());
    assertEquals(0, new java.math.BigDecimal("2000").add(new java.math.BigDecimal(total)).compareTo(new java.math.BigDecimal(res.get("expectedCash").asText())));
    assertEquals(0, new java.math.BigDecimal(total).compareTo(new java.math.BigDecimal(res.at("/summary/sales/grandTotal").asText())));
    assertEquals(1, res.at("/summary/bills/paidCount").asInt());
    assertTrue(res.at("/summary/warnings").toString().contains("short by"), res.at("/summary/warnings").toString());
    assertTrue(res.at("/summary/warnings").toString().contains("still open"), res.at("/summary/warnings").toString());
    assertEquals(1, eodMails(f)); String closing = res.get("id").asText();
    var vars = jdbc.queryForObject("select payload::text from notification_outbox where tenant_id=? and template_code='EOD_SUMMARY'", String.class, owner.tenant());
    assertTrue(vars.contains("\"counted\""), vars);
    var rendered = app.galla.notify.EmailTemplates.render("EOD_SUMMARY", new java.util.HashMap<>(om.readValue(vars, new com.fasterxml.jackson.core.type.TypeReference<Map<String, String>>() {})));
    assertTrue(rendered.subject().startsWith("Day summary — "), rendered.subject()); assertTrue(rendered.body().contains("Cash drawer"), rendered.body()); assertTrue(rendered.body().contains("Item A"), rendered.body());

    post(owner, "/api/v1/day-closing/close", closeBody(f, "1", true)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DAY_ALREADY_CLOSED"));
    post(owner, "/api/v1/orders", Map.of("outletId", owner.outlet(), "orderType", "TAKEAWAY")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DAY_CLOSED"));
    post(owner, "/api/v1/orders/" + running + "/bills", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DAY_CLOSED"));
    get(owner, "/api/v1/day-closing/current?outletId=" + owner.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CLOSED")).andExpect(jsonPath("$.closingId").value(closing));
    get(manager, "/api/v1/day-closing/recent?outletId=" + owner.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
    get(manager, "/api/v1/day-closing/" + closing).andExpect(status().isOk()).andExpect(jsonPath("$.summary.outlet.name").exists());
    get(cashier, "/api/v1/day-closing/recent?outletId=" + owner.outlet()).andExpect(status().isForbidden());
    get(owner, "/api/v1/day-closing/" + UUID.randomUUID()).andExpect(status().isNotFound());

    post(manager, "/api/v1/day-closing/" + closing + "/resend-email", Map.of()).andExpect(status().isOk());
    assertEquals(2, eodMails(f), "a resend is a new email");
    post(manager, "/api/v1/day-closing/" + closing + "/reopen", Map.of("reason", "Missed a bill")).andExpect(status().isForbidden());
    post(owner, "/api/v1/day-closing/" + closing + "/reopen", Map.of("reason", "x")).andExpect(status().isUnprocessableEntity());
    post(owner, "/api/v1/day-closing/" + closing + "/reopen", Map.of("reason", "Missed a bill")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OPEN")).andExpect(jsonPath("$.reopenCount").value(1));
    post(owner, "/api/v1/day-closing/" + closing + "/reopen", Map.of("reason", "Missed a bill")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_CLOSED"));
    post(owner, "/api/v1/day-closing/" + closing + "/resend-email", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_CLOSED"));
    post(owner, "/api/v1/orders/" + running + "/bills", Map.of()).andExpect(status().isCreated());
    post(owner, "/api/v1/day-closing/close", closeBody(f, "5000", false)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OPEN_ORDERS"));   // a billed but unpaid order still counts as open
  }

  @Test void theEndOfDayEmailSettingsAreValidatedAndTheProvisionalSummaryIsQueuedOnce() throws Exception {
    var f = fixture(); var owner = f.a(); var url = "/api/v1/outlets/" + owner.outlet();
    long version = body(get(owner, url).andReturn()).get("version").asLong();
    patch(owner, url, Map.of("eodEmailEnabled", true, "version", version)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("EOD_TIME_REQUIRED"));
    patch(owner, url, Map.of("eodEmailTime", "25:00", "version", version)).andExpect(status().isUnprocessableEntity());
    patch(owner, url, Map.of("eodEmailRecipients", List.of("not-an-email"), "version", version)).andExpect(status().isUnprocessableEntity());
    patch(owner, url, Map.of("eodEmailRecipients", List.of("a@x.io", "b@x.io", "c@x.io", "d@x.io", "e@x.io", "f@x.io"), "version", version)).andExpect(status().isUnprocessableEntity());
    patch(owner, url, Map.of("eodEmailEnabled", true, "eodEmailTime", "04:00", "eodEmailRecipients", List.of("Boss@X.io", "ops@x.io"), "version", version)).andExpect(status().isOk())
        .andExpect(jsonPath("$.eodEmailEnabled").value(true)).andExpect(jsonPath("$.eodEmailTime").value("04:00")).andExpect(jsonPath("$.eodEmailRecipients[0]").value("boss@x.io")).andExpect(jsonPath("$.eodEmailRecipients.length()").value(2));
    var o = v1Order(f); post(owner, "/api/v1/orders/" + o + "/bills", Map.of()).andExpect(status().isCreated());

    dayClose.sendProvisional();
    assertEquals(2, eodMails(f), "one provisional summary for each address");
    assertEquals(2, jdbc.queryForObject("select count(*) from notification_outbox where tenant_id=? and dedupe_key like 'eod-prov:%'", Integer.class, owner.tenant()));
    assertEquals("true", jdbc.queryForObject("select payload->>'provisional' from notification_outbox where tenant_id=? and template_code='EOD_SUMMARY' limit 1", String.class, owner.tenant()));
    dayClose.sendProvisional();
    assertEquals(2, eodMails(f), "running the job again does not repeat the email");

    post(owner, "/api/v1/day-closing/close", closeBody(f, "0", true)).andExpect(status().isCreated());
    assertEquals(4, eodMails(f), "the real summary goes to the same two addresses");
    assertEquals(2, jdbc.queryForObject("select count(*) from notification_outbox where tenant_id=? and template_code='EOD_SUMMARY' and recipient in ('boss@x.io','ops@x.io') and payload->>'provisional'='false'", Integer.class, owner.tenant()));
    dayClose.sendProvisional();
    assertEquals(4, eodMails(f), "no provisional email once the day is closed");
    long v2 = body(get(owner, url).andReturn()).get("version").asLong();
    patch(owner, url, Map.of("eodEmailRecipients", List.of(), "eodEmailEnabled", false, "eodEmailTime", "", "version", v2)).andExpect(status().isOk()).andExpect(jsonPath("$.eodEmailRecipients.length()").value(0)).andExpect(jsonPath("$.eodEmailTime").doesNotExist());
  }

  // ---- payment accounts and manual UPI (plan 9.2, 21) ----
  private org.springframework.test.web.servlet.ResultActions putJson(Acct a, String url, Object body) throws Exception {
    return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(url).header("Authorization", "Bearer " + a.token()).contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(json(body)));
  }
  private org.springframework.test.web.servlet.ResultActions deleteIt(Acct a, String url) throws Exception { return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(url).header("Authorization", "Bearer " + a.token())); }
  @Autowired app.galla.billing.BillingRepository billingRepo;
  private int accountMails(Fx f) { return jdbc.queryForObject("select count(*) from notification_outbox where tenant_id=? and template_code='PAYMENT_ACCOUNT_CHANGED'", Integer.class, f.a().tenant()); }
  private String payStatus(String payment) { return jdbc.queryForObject("select status from payments where id=?::uuid", String.class, payment); }
  private String addAccount(Fx f, String label, String vpa) throws Exception {
    return body(post(f.a(), "/api/v1/payment-accounts", Map.of("outletId", f.a().outlet(), "label", label, "vpa", vpa, "payeeName", "Shop Name")).andExpect(status().isCreated()).andReturn()).get("id").asText();
  }

  @Test void onlyTheOwnerManagesPaymentAccountsAndEveryChangeIsAuditedAndEmailed() throws Exception {
    var f = fixture(); var owner = f.a(); var manager = staff(owner, "MANAGER"); var cashier = staff(owner, "CASHIER");
    var body = new java.util.HashMap<String, Object>(Map.of("outletId", owner.outlet(), "label", "Counter", "vpa", "shop@okbank", "payeeName", "Shop\u0007 Name"));
    post(manager, "/api/v1/payment-accounts", body).andExpect(status().isForbidden());
    post(cashier, "/api/v1/payment-accounts", body).andExpect(status().isForbidden());
    body.put("vpa", "not a upi id"); post(owner, "/api/v1/payment-accounts", body).andExpect(status().isUnprocessableEntity());
    body.put("vpa", "shop@okbank"); body.put("payeeName", " "); post(owner, "/api/v1/payment-accounts", body).andExpect(status().isUnprocessableEntity());
    body.put("payeeName", "Shop\u0007 Name"); body.put("outletId", UUID.randomUUID()); post(owner, "/api/v1/payment-accounts", body).andExpect(status().isNotFound());
    body.put("outletId", owner.outlet());
    var first = body(post(owner, "/api/v1/payment-accounts", body).andExpect(status().isCreated()).andExpect(jsonPath("$.isDefault").value(true)).andExpect(jsonPath("$.qrMode").value("GENERATED")).andReturn());
    assertEquals("Shop Name", first.get("payeeName").asText(), "control characters are removed");
    assertEquals(1, accountMails(f)); String a1 = first.get("id").asText();
    String a2 = addAccount(f, "Owner phone", "boss@ybl");
    get(owner, "/api/v1/payment-accounts?outletId=" + owner.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].vpa").value("shop@okbank"));
    get(manager, "/api/v1/payment-accounts?outletId=" + owner.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].vpa").doesNotExist()).andExpect(jsonPath("$[0].payeeName").doesNotExist()).andExpect(jsonPath("$[0].label").value("Counter"));
    get(cashier, "/api/v1/payment-accounts?outletId=" + owner.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$[1].vpa").doesNotExist());
    get(owner, "/api/v1/payment-accounts?outletId=" + UUID.randomUUID()).andExpect(status().isNotFound());

    post(manager, "/api/v1/payment-accounts/" + a2 + "/default", Map.of()).andExpect(status().isForbidden());
    post(owner, "/api/v1/payment-accounts/" + a2 + "/default", Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.isDefault").value(true));
    get(owner, "/api/v1/payment-accounts?outletId=" + owner.outlet()).andExpect(jsonPath("$[0].id").value(a2)).andExpect(jsonPath("$[1].isDefault").value(false));
    int before = accountMails(f);
    putJson(owner, "/api/v1/payment-accounts/" + a1, Map.of("vpa", "new.shop@okbank"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.vpa").value("new.shop@okbank"));
    assertEquals(before + 1, accountMails(f), "changing a UPI ID emails the owners");
    assertTrue(jdbc.queryForObject("select payload->>'change' from notification_outbox where tenant_id=? and template_code='PAYMENT_ACCOUNT_CHANGED' order by created_at desc limit 1", String.class, owner.tenant()).contains("shop@okbank to new.shop@okbank"));
    putJson(owner, "/api/v1/payment-accounts/" + a1, Map.of()).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("NOTHING_TO_CHANGE"));
    putJson(owner, "/api/v1/payment-accounts/" + UUID.randomUUID(), Map.of("label", "x")).andExpect(status().isNotFound());
    deleteIt(owner, "/api/v1/payment-accounts/" + a2).andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false)).andExpect(jsonPath("$.isDefault").value(false));
    post(owner, "/api/v1/payment-accounts/" + a2 + "/default", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACCOUNT_INACTIVE"));
    get(manager, "/api/v1/payment-accounts?outletId=" + owner.outlet()).andExpect(jsonPath("$.length()").value(1));
    for (var action : List.of("PAYMENT_ACCOUNT_ADDED", "PAYMENT_ACCOUNT_CHANGED", "PAYMENT_ACCOUNT_DEFAULT_CHANGED"))
      assertTrue(jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action=?", Integer.class, owner.tenant(), action) >= 1, action);
  }

  @Test void aUpiQrLocksTheBalanceAndOnlyAConfirmedPaymentCountsAsPaid() throws Exception {
    var f = fixture(); var owner = f.a(); var cashier = staff(owner, "CASHIER");
    var o = v1Order(f); var bill = id(post(owner, "/api/v1/orders/" + o + "/bills", Map.of()).andExpect(status().isCreated()));
    post(cashier, "/api/v1/bills/" + bill + "/upi-qr", Map.of()).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("NO_PAYMENT_ACCOUNT"));
    String acct = addAccount(f, "Counter", "shop@okbank");
    post(owner, "/api/v1/bills/" + bill + "/upi-qr", Map.of("paymentAccountId", UUID.randomUUID())).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("NO_PAYMENT_ACCOUNT"));
    post(owner, "/api/v1/bills/" + bill + "/payments", Map.of("method", "CASH", "amount", "100.00")).andExpect(status().isCreated());
    String remaining = body(get(owner, "/api/v1/bills/" + bill).andReturn()).get("remaining").asText();

    var q1 = body(post(cashier, "/api/v1/bills/" + bill + "/upi-qr", Map.of()).andExpect(status().isCreated()).andExpect(jsonPath("$.confirmation").value("MANUAL")).andExpect(jsonPath("$.upiId").value("shop@okbank")).andReturn());
    assertEquals(0, new java.math.BigDecimal(remaining).compareTo(new java.math.BigDecimal(q1.get("amount").asText())), "the QR is for the balance, not the full bill");
    assertTrue(q1.get("qrPayload").asText().startsWith("upi://pay?pa=shop%40okbank&pn=Shop%20Name&am=" + new java.math.BigDecimal(remaining).setScale(2).toPlainString()), q1.get("qrPayload").asText());
    assertTrue(q1.get("qrPayload").asText().contains("&cu=INR&tn="), q1.get("qrPayload").asText());
    var view = body(get(owner, "/api/v1/bills/" + bill).andReturn());
    assertEquals("GENERATED", view.get("status").asText()); assertEquals("100.00", view.get("amountPaid").asText());
    String p1 = q1.get("paymentId").asText(); assertEquals("PENDING", payStatus(p1));

    var q2 = body(post(owner, "/api/v1/bills/" + bill + "/upi-qr", Map.of("paymentAccountId", acct)).andExpect(status().isCreated()).andReturn()); String p2 = q2.get("paymentId").asText();
    assertEquals("FAILED", payStatus(p1), "a new QR replaces the old one"); assertEquals("PENDING", payStatus(p2));
    post(cashier, "/api/v1/payments/" + p1 + "/confirm", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_NOT_PENDING"));
    get(owner, "/api/v1/day-closing/current?outletId=" + owner.outlet()).andExpect(jsonPath("$.readiness.pendingUpi").value(1));
    post(cashier, "/api/v1/payments/" + p2 + "/confirm", Map.of("reference", "UTR123456")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PAID")).andExpect(jsonPath("$.remaining").value("0.00"));
    assertEquals("SUCCESS", payStatus(p2)); assertNotNull(jdbc.queryForObject("select confirmed_by from payments where id=?::uuid", Object.class, p2));
    assertEquals("UTR123456", jdbc.queryForObject("select reference from payments where id=?::uuid", String.class, p2));
    assertEquals(acct, jdbc.queryForObject("select payment_account_id::text from payments where id=?::uuid", String.class, p2));
    post(cashier, "/api/v1/payments/" + p2 + "/confirm", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_NOT_PENDING"));
    post(cashier, "/api/v1/bills/" + bill + "/upi-qr", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BILL_ALREADY_PAID"));
    assertTrue(jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='PAYMENT_RECORDED' and after_data->>'method'='UPI'", Integer.class, owner.tenant()) >= 1);

    var close = body(post(owner, "/api/v1/day-closing/close", closeBody(f, "5000", true)).andExpect(status().isCreated()).andReturn());
    assertEquals(1, close.at("/summary/manualUpi").size()); assertEquals(1, close.at("/summary/manualUpi/0/count").asInt());
    assertEquals(0, new java.math.BigDecimal(remaining).compareTo(new java.math.BigDecimal(close.at("/summary/manualUpi/0/amount").asText())));
    var mailVars = om.readValue(jdbc.queryForObject("select payload::text from notification_outbox where tenant_id=? and template_code='EOD_SUMMARY' limit 1", String.class, owner.tenant()), new com.fasterxml.jackson.core.type.TypeReference<Map<String, String>>() {});
    assertTrue(app.galla.notify.EmailTemplates.render("EOD_SUMMARY", new java.util.HashMap<>(mailVars)).body().contains("UPI confirmed by hand"));
  }

  @Test void upiQrsCanBeCancelledExpireAndDieWithAVoidedBill() throws Exception {
    var f = fixture(); var owner = f.a(); var other = fixture().a();
    addAccount(f, "Counter", "shop@okbank");
    var o = v1Order(f); var bill = id(post(owner, "/api/v1/orders/" + o + "/bills", Map.of()).andExpect(status().isCreated()));

    String p1 = body(post(owner, "/api/v1/bills/" + bill + "/upi-qr", Map.of()).andReturn()).get("paymentId").asText();
    post(other, "/api/v1/payments/" + p1 + "/confirm", Map.of()).andExpect(status().isNotFound());
    post(other, "/api/v1/payments/" + p1 + "/cancel", Map.of()).andExpect(status().isNotFound());
    post(owner, "/api/v1/payments/" + p1 + "/cancel", Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("GENERATED"));
    assertEquals("FAILED", payStatus(p1));
    post(owner, "/api/v1/payments/" + p1 + "/cancel", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_NOT_PENDING"));

    String p2 = body(post(owner, "/api/v1/bills/" + bill + "/upi-qr", Map.of()).andReturn()).get("paymentId").asText();
    jdbc.update("update payments set expires_at = now() - interval '1 minute' where id = ?::uuid", p2);
    post(owner, "/api/v1/payments/" + p2 + "/confirm", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_EXPIRED"));
    assertEquals("EXPIRED", payStatus(p2));
    assertEquals("0.00", body(get(owner, "/api/v1/bills/" + bill).andReturn()).get("amountPaid").asText());

    String p3 = body(post(owner, "/api/v1/bills/" + bill + "/upi-qr", Map.of()).andReturn()).get("paymentId").asText();
    jdbc.update("update payments set expires_at = now() - interval '1 minute' where id = ?::uuid", p3);
    assertTrue(billingRepo.expirePending(java.time.Instant.now().plusSeconds(1)) >= 1, "the job expires unconfirmed QRs");
    assertEquals("EXPIRED", payStatus(p3));

    String p4 = body(post(owner, "/api/v1/bills/" + bill + "/upi-qr", Map.of()).andReturn()).get("paymentId").asText();
    post(owner, "/api/v1/bills/" + bill + "/void", Map.of("reason", "Wrong order entered")).andExpect(status().isOk());
    assertEquals("FAILED", payStatus(p4), "voiding the bill cancels its waiting QR");
    post(owner, "/api/v1/payments/" + p4 + "/confirm", Map.of()).andExpect(status().isConflict());
    post(owner, "/api/v1/bills/" + bill + "/upi-qr", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BILL_VOID"));
  }

  // ---- kitchen board (plan S8) ----
  @Test void theKitchenBoardShowsOpenKotsOldestFirstWithAgeColoursAndDropsPaidOrders() throws Exception {
    var f = fixture(); var owner = f.a(); var kitchen = staff(owner, "KITCHEN"); var captain = staff(owner, "CAPTAIN"); var rider = staff(owner, "RIDER"); var board = "/api/v1/kitchen/board?outletId=" + owner.outlet();
    get(kitchen, board).andExpect(status().isOk()).andExpect(jsonPath("$.stations.length()").value(0));
    var o1 = takeaway(owner); add(owner, o1, f.itemA(), "2"); add(owner, o1, f.itemB(), "1");
    get(kitchen, board).andExpect(jsonPath("$.stations.length()").value(0));   // a draft line has not been sent, so the kitchen does not see it
    post(owner, "/api/v1/orders/" + o1 + "/kots", Map.of()).andExpect(status().isCreated());
    var o2 = takeaway(owner); add(owner, o2, f.itemB(), "1"); post(owner, "/api/v1/orders/" + o2 + "/kots", Map.of()).andExpect(status().isCreated());
    jdbc.update("update kots set created_at = now() - interval '15 minutes' where order_id = ?", o1);

    var b = body(get(captain, board).andExpect(status().isOk()).andReturn());
    assertEquals(1, b.get("stations").size()); var cards = b.at("/stations/0/cards");
    assertEquals(2, cards.size()); assertEquals("No station", b.at("/stations/0/name").asText());
    assertEquals(o1.toString(), cards.get(0).get("orderId").asText(), "the oldest card is first");
    assertEquals("WARN", cards.get(0).get("level").asText()); assertTrue(cards.get(0).get("ageMinutes").asLong() >= 15);
    assertEquals("NORMAL", cards.get(1).get("level").asText());
    assertEquals(2, cards.get(0).get("items").size()); assertEquals("2", cards.get(0).at("/items/0/quantity").asText()); assertTrue(cards.get(0).at("/items/0/name").asText().startsWith("Item A"));
    assertEquals("TAKEAWAY", cards.get(0).get("orderType").asText());
    jdbc.update("update kots set created_at = now() - interval '25 minutes' where order_id = ?", o1);
    assertEquals("LATE", body(get(kitchen, board).andReturn()).at("/stations/0/cards/0/level").asText());

    var bill = id(post(owner, "/api/v1/orders/" + o1 + "/bills", Map.of()).andExpect(status().isCreated()));
    assertEquals(2, body(get(kitchen, board).andReturn()).at("/stations/0/cards").size(), "a billed but unpaid order is still being served");
    String total = body(get(owner, "/api/v1/bills/" + bill).andReturn()).get("grandTotal").asText();
    post(owner, "/api/v1/bills/" + bill + "/payments", Map.of("method", "CASH", "amount", total)).andExpect(status().isCreated());
    var after = body(get(kitchen, board).andReturn()).at("/stations/0/cards");
    assertEquals(1, after.size()); assertEquals(o2.toString(), after.get(0).get("orderId").asText(), "a paid order leaves the board");

    var stn = UUID.randomUUID();
    jdbc.update("insert into kitchen_stations(id, tenant_id, outlet_id, name, sla_warn_minutes, sla_late_minutes) values (?,?,?,?,1,2)", stn, owner.tenant(), owner.outlet(), "Tandoor");
    jdbc.update("update kots set station_id = ?, created_at = now() - interval '90 seconds' where order_id = ?", stn, o2);
    var st = body(get(kitchen, board).andReturn()).at("/stations/0");
    assertEquals("Tandoor", st.get("name").asText()); assertEquals(1, st.get("warnMinutes").asInt()); assertEquals("WARN", st.at("/cards/0/level").asText());
    jdbc.update("update orders set status = 'CANCELLED' where id = ?", o2);
    get(kitchen, board).andExpect(jsonPath("$.stations.length()").value(0));   // a cancelled order leaves the board

    get(rider, board).andExpect(status().isForbidden());
    get(kitchen, "/api/v1/kitchen/board?outletId=" + UUID.randomUUID()).andExpect(status().isNotFound());
    get(fixture().a(), board).andExpect(status().isNotFound());
    mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(board)).andExpect(status().isUnauthorized());
  }

  @Test void orderScreenCatalogCountsHowOftenEachItemWasOrderedRecently() throws Exception {
    var f = fixture(); var a = f.a(); var url = "/api/v1/catalog/pos?outletId=" + a.outlet();
    var before = body(get(a, url).andReturn()).get("items");
    for (var it : before) assertEquals(0, it.get("soldRecently").asInt(), "nothing ordered yet");
    var o = takeaway(a); add(a, o, f.itemA(), "1"); add(a, o, f.itemA(), "2"); add(a, o, f.itemB(), "1");
    int sold = 0, other = 0;
    for (var it : body(get(a, url).andReturn()).get("items")) {
      if (it.get("id").asText().equals(f.itemA().toString())) sold = it.get("soldRecently").asInt();
      if (it.get("id").asText().equals(f.itemB().toString())) other = it.get("soldRecently").asInt();
    }
    assertEquals(2, sold, "two lines of the same item"); assertEquals(1, other);
  }

  @Test void kitchenStaffMoveLinesThroughTheirStatusesAndBumpTickets() throws Exception {
    var f = fixture(); var owner = f.a(); var kitchen = staff(owner, "KITCHEN"); var cashier = staff(owner, "CASHIER"); var board = "/api/v1/kitchen/board?outletId=" + owner.outlet();
    var o = takeaway(owner); add(owner, o, f.itemA(), "2"); add(owner, o, f.itemB(), "1");
    var draft = body(get(owner, "/api/v1/orders/" + o).andReturn()).at("/items/0/id").asText();
    post(kitchen, "/api/v1/order-items/" + draft + "/kitchen-status", Map.of("to", "PREPARING")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ITEM_NOT_SENT"));
    post(owner, "/api/v1/orders/" + o + "/kots", Map.of()).andExpect(status().isCreated());
    var items = body(get(kitchen, board).andReturn()).at("/stations/0/cards/0/items");
    assertEquals(2, items.size()); assertEquals("NEW", items.get(0).get("status").asText());
    var first = items.get(0).get("id").asText(); var second = items.get(1).get("id").asText();
    var kot = body(get(kitchen, board).andReturn()).at("/stations/0/cards/0/kotId").asText();

    post(kitchen, "/api/v1/order-items/" + first + "/kitchen-status", Map.of("to", "SERVED")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ILLEGAL_KITCHEN_TRANSITION"));
    post(cashier, "/api/v1/order-items/" + first + "/kitchen-status", Map.of("to", "PREPARING")).andExpect(status().isForbidden());
    post(kitchen, "/api/v1/order-items/" + first + "/kitchen-status", Map.of("to", "COOKED")).andExpect(status().isUnprocessableEntity());
    post(kitchen, "/api/v1/order-items/" + UUID.randomUUID() + "/kitchen-status", Map.of("to", "PREPARING")).andExpect(status().isNotFound());
    post(fixture().a(), "/api/v1/order-items/" + first + "/kitchen-status", Map.of("to", "PREPARING")).andExpect(status().isNotFound());

    post(kitchen, "/api/v1/order-items/" + first + "/kitchen-status", Map.of("to", "PREPARING")).andExpect(status().isOk());
    assertEquals("PREPARING", body(get(owner, "/api/v1/orders/" + o).andReturn()).at("/items/0/kitchenStatus").asText(), "the order screen sees it too");
    post(kitchen, "/api/v1/order-items/" + second + "/kitchen-status", Map.of("to", "READY")).andExpect(status().isOk());
    post(kitchen, "/api/v1/order-items/" + second + "/kitchen-status", Map.of("to", "PREPARING")).andExpect(status().isOk());   // recall
    post(kitchen, "/api/v1/order-items/" + second + "/kitchen-status", Map.of("to", "READY")).andExpect(status().isOk());
    assertNotEquals("DONE", body(get(kitchen, board).andReturn()).at("/stations/0/cards/0/level").asText(), "a line is still being prepared");

    post(kitchen, "/api/v1/kots/" + kot + "/bump", Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.items").value(2));
    var after = body(get(kitchen, board).andReturn()).at("/stations/0/cards/0");
    assertEquals("DONE", after.get("level").asText());
    post(kitchen, "/api/v1/kots/" + kot + "/bump", Map.of()).andExpect(status().isOk());
    post(kitchen, "/api/v1/kots/" + kot + "/bump", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOTHING_TO_BUMP"));
    post(cashier, "/api/v1/kots/" + kot + "/bump", Map.of()).andExpect(status().isForbidden());
    post(kitchen, "/api/v1/kots/" + UUID.randomUUID() + "/bump", Map.of()).andExpect(status().isNotFound());
    assertEquals(6, jdbc.queryForObject("select count(*) from audit_logs where tenant_id = ? and action in ('KITCHEN_STATUS','KOT_BUMPED')", Integer.class, owner.tenant()), "four line moves and two bumps are audited");
  }

  long outletVersion(Acct a) throws Exception { return body(get(a, "/api/v1/outlets/" + a.outlet()).andExpect(status().isOk()).andReturn()).get("version").asLong(); }

  @Test void legalFieldsAreValidatedAndSnapshottedOnTheBill() throws Exception {
    var f = fixture(); var a = f.a();
    patch(a, "/api/v1/outlets/" + a.outlet(), Map.of("gstin", "27ABCDE1234F1Z5", "stateCode", "29", "version", outletVersion(a)))
        .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("INVALID_GSTIN_FORMAT"));
    patch(a, "/api/v1/outlets/" + a.outlet(), Map.of("gstin", "27ABCDE1234F1Z5", "pan", "ZZZZZ9999Z", "version", outletVersion(a)))
        .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("INVALID_GSTIN_FORMAT"));
    patch(a, "/api/v1/outlets/" + a.outlet(), Map.of("gstin", "27ABCDE1234F1Z5", "stateCode", "27", "pan", "ABCDE1234F", "legalName", "Spice Hub Pvt Ltd", "registrationType", "REGULAR",
        "documentTitle", "TAX_INVOICE", "printHsn", true, "billLanguage", "hi", "version", outletVersion(a)))
        .andExpect(status().isOk()).andExpect(jsonPath("$.legalName").value("Spice Hub Pvt Ltd")).andExpect(jsonPath("$.printHsn").value(true)).andExpect(jsonPath("$.billLanguage").value("hi"));

    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Hsn")).andExpect(status().isCreated()));
    post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Bad", "basePrice", "10.00", "hsnSacCode", "12"))
        .andExpect(status().isCreated());
    post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Bad2", "basePrice", "10.00", "hsnSacCode", "1"))
        .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("INVALID_HSN_CODE"));
    var tea = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Tea", "basePrice", "30.00", "hsnSacCode", "996331")).andExpect(status().isCreated())
        .andExpect(jsonPath("$.hsnSacCode").value("996331")));

    var o = takeaway(a); add(a, o, tea, "1");
    post(a, "/api/v1/orders/" + o + "/bills", Map.of()).andExpect(status().isCreated())
        .andExpect(jsonPath("$.header.legalName").value("Spice Hub Pvt Ltd")).andExpect(jsonPath("$.header.gstin").value("27ABCDE1234F1Z5"))
        .andExpect(jsonPath("$.header.documentTitle").value("TAX_INVOICE")).andExpect(jsonPath("$.header.printHsn").value(true)).andExpect(jsonPath("$.lines[0].hsn").value("996331"));
    // later changes to the settings do not rewrite an existing bill
    patch(a, "/api/v1/outlets/" + a.outlet(), Map.of("legalName", "Renamed Ltd", "version", outletVersion(a))).andExpect(status().isOk());
    var bills = get(a, "/api/v1/orders/" + o + "/bills").andExpect(status().isOk()).andReturn();
    assertEquals("Spice Hub Pvt Ltd", body(bills).get(0).at("/header/legalName").asText());
  }

  @Test void ordersHistoryListsOrdersWithBillsAndPaymentsForOwnerAndManagerOnly() throws Exception {
    var f = fixture(); var a = f.a(); var cashier = staff(a, "CASHIER"); var manager = staff(a, "MANAGER");
    var o1 = v1Order(f); var bill1 = body(post(a, "/api/v1/orders/" + o1 + "/bills", Map.of()).andExpect(status().isCreated()).andReturn());
    post(a, "/api/v1/bills/" + bill1.get("id").asText() + "/payments", Map.of("method", "CASH", "amount", bill1.get("grandTotal").asText())).andExpect(status().isCreated());
    var open = takeaway(a); add(a, open, f.itemA(), "1");
    var cancelled = takeaway(a); post(a, "/api/v1/orders/" + cancelled + "/cancel", Map.of("reason", "Guest left")).andReturn();

    var all = body(get(a, reports(f, "orders")).andExpect(status().isOk()).andReturn());
    assertEquals(3, all.size());
    var billed = body(get(manager, reports(f, "orders?status=PAID")).andExpect(status().isOk()).andReturn());
    assertEquals(1, billed.size()); assertEquals(o1.toString(), billed.get(0).get("id").asText()); assertEquals("CASH", billed.get(0).get("methods").asText());
    assertTrue(billed.get(0).get("bills").asText().startsWith("B-")); assertEquals("TAKEAWAY", body(get(a, reports(f, "orders?status=OPEN")).andReturn()).get(0).get("orderType").asText());
    assertEquals(1, body(get(a, reports(f, "orders?status=CANCELLED")).andReturn()).size());
    get(a, reports(f, "orders?status=NOPE")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("BAD_STATUS"));
    get(a, reports(f, "orders?type=NOPE")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("BAD_TYPE"));
    get(cashier, reports(f, "orders")).andExpect(status().isForbidden());
  }

  @Test void printersAndPrintingWorkForBrowserAndAgentPrinters() throws Exception {
    var f = fixture(); var a = f.a(); var captain = staff(a, "CAPTAIN"); var cashier = staff(a, "CASHIER");
    var o = v1Order(f); var bill = body(post(a, "/api/v1/orders/" + o + "/bills", Map.of()).andExpect(status().isCreated()).andReturn());
    var billId = bill.get("id").asText();
    // nothing configured yet: the browser prints an 80 mm page
    var r = body(post(cashier, "/api/v1/bills/" + billId + "/print", Map.of()).andExpect(status().isOk()).andReturn());
    assertEquals("HTML", r.get("mode").asText()); assertTrue(r.get("html").asText().contains(bill.get("billNumber").asText())); assertTrue(r.get("html").asText().contains("size:80mm auto"));
    post(captain, "/api/v1/bills/" + billId + "/print", Map.of()).andExpect(status().isForbidden());
    get(cashier, "/api/v1/printers?outletId=" + a.outlet()).andExpect(status().isForbidden());

    // validations
    post(a, "/api/v1/printers", Map.of("outletId", a.outlet(), "name", "Counter", "purpose", "BILL", "paperWidthMm", "70", "connection", "BROWSER")).andExpect(status().isUnprocessableEntity());
    post(a, "/api/v1/printers", Map.of("outletId", a.outlet(), "name", "Counter", "purpose", "BILL", "paperWidthMm", "80", "connection", "AGENT")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("AGENT_REQUIRED"));
    post(a, "/api/v1/printers", Map.of("outletId", a.outlet(), "name", "Counter", "purpose", "BILL", "paperWidthMm", "80", "connection", "BROWSER", "deviceAddress", "lpt1")).andExpect(status().isUnprocessableEntity());

    var browser = id(post(a, "/api/v1/printers", Map.of("outletId", a.outlet(), "name", "Front desk", "purpose", "BILL", "paperWidthMm", "58", "connection", "BROWSER")).andExpect(status().isCreated()));
    var t1 = body(post(a, "/api/v1/printers/" + browser + "/test", Map.of()).andExpect(status().isOk()).andReturn());
    assertEquals("HTML", t1.get("mode").asText()); assertTrue(t1.get("html").asText().contains("GALLA TEST PRINT") && t1.get("html").asText().contains("size:58mm auto"));
    assertTrue(body(post(cashier, "/api/v1/bills/" + billId + "/print", Map.of("duplicate", true)).andReturn()).get("html").asText().contains("** DUPLICATE **"));

    // an agent printer queues ESC/POS bytes as a job
    var agent = UUID.randomUUID(); jdbc.update("insert into print_agents(id,tenant_id,outlet_id,name,token_hash) values (?,?,?,?,?)", agent, a.tenant(), a.outlet(), "Counter PC", "hash-" + agent);
    var agentPrinter = id(post(a, "/api/v1/printers", Map.of("outletId", a.outlet(), "name", "Thermal", "purpose", "BILL", "paperWidthMm", "80", "connection", "AGENT", "agentId", agent, "deviceAddress", "tcp://192.168.1.50:9100")).andExpect(status().isCreated()));
    patch(a, "/api/v1/printers/" + browser, Map.of("active", false)).andExpect(status().isOk());
    var job = body(post(cashier, "/api/v1/bills/" + billId + "/print", Map.of()).andExpect(status().isOk()).andReturn());
    assertEquals("JOB", job.get("mode").asText());
    assertEquals(1, jdbc.queryForObject("select count(*) from print_jobs where id=? and printer_id=? and doc_type='BILL' and status='PENDING' and get_byte(payload,0)=27 and get_byte(payload,1)=64", Integer.class, UUID.fromString(job.get("jobId").asText()), agentPrinter));
    post(cashier, "/api/v1/bills/" + billId + "/print", Map.of("printerId", browser)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRINTER_INACTIVE"));

    // kitchen tickets
    var kotPrinter = id(post(a, "/api/v1/printers", Map.of("outletId", a.outlet(), "name", "Kitchen", "purpose", "KOT", "paperWidthMm", "80", "connection", "BROWSER")).andExpect(status().isCreated()));
    post(cashier, "/api/v1/bills/" + billId + "/print", Map.of("printerId", kotPrinter)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("WRONG_PRINTER"));
    var o2 = takeaway(a); add(a, o2, f.itemA(), "2"); post(a, "/api/v1/orders/" + o2 + "/kots", Map.of()).andExpect(status().isCreated());
    var kot = jdbc.queryForObject("select id from kots where order_id=?", UUID.class, o2);
    var k = body(post(captain, "/api/v1/kots/" + kot + "/print", Map.of()).andExpect(status().isOk()).andReturn());
    assertEquals("HTML", k.get("mode").asText()); assertTrue(k.get("html").asText().contains("KOT #") && k.get("html").asText().contains("2 x "));
    post(captain, "/api/v1/kots/" + UUID.randomUUID() + "/print", Map.of()).andExpect(status().isNotFound());
    assertEquals(3, body(get(a, "/api/v1/printers?outletId=" + a.outlet()).andExpect(status().isOk()).andReturn()).size());
  }

  private org.springframework.test.web.servlet.ResultActions agentCall(String token, String url, Object body) throws Exception {
    var rq = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(url).contentType("application/json").content(om.writeValueAsString(body == null ? Map.of() : body));
    if (token != null) rq = rq.header("X-Agent-Token", token);
    return mvc.perform(rq);
  }

  @Test void printAgentCollectsJobsRetriesAndTheKitchenTicketPrintsByItself() throws Exception {
    var f = fixture(); var a = f.a(); var cashier = staff(a, "CASHIER");
    post(cashier, "/api/v1/print-agents", Map.of("outletId", a.outlet(), "name", "PC")).andExpect(status().isForbidden());
    var created = body(post(a, "/api/v1/print-agents", Map.of("outletId", a.outlet(), "name", "Counter PC")).andExpect(status().isCreated()).andReturn());
    var token = created.get("token").asText(); var agentId = created.get("id").asText();
    assertTrue(token.startsWith("galla_agt_"));
    assertEquals(0, jdbc.queryForObject("select count(*) from print_agents where token_hash=?", Integer.class, token));   // only the hash is stored
    var listed = body(get(a, "/api/v1/print-agents?outletId=" + a.outlet()).andExpect(status().isOk()).andReturn());
    assertEquals(1, listed.size()); assertFalse(listed.get(0).get("online").asBoolean()); assertFalse(listed.get(0).has("token"));

    agentCall(null, "/api/v1/agent/poll", null).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("AGENT_TOKEN_INVALID"));
    agentCall("galla_agt_nope", "/api/v1/agent/poll", null).andExpect(status().isUnauthorized());
    assertEquals(0, body(agentCall(token, "/api/v1/agent/poll", null).andExpect(status().isOk()).andReturn()).size());
    assertTrue(body(get(a, "/api/v1/print-agents?outletId=" + a.outlet()).andReturn()).get(0).get("online").asBoolean());

    var bill = body(post(a, "/api/v1/orders/" + v1Order(f) + "/bills", Map.of()).andExpect(status().isCreated()).andReturn());
    id(post(a, "/api/v1/printers", Map.of("outletId", a.outlet(), "name", "Thermal", "purpose", "BILL", "paperWidthMm", "80", "connection", "AGENT", "agentId", agentId, "deviceAddress", "tcp://192.168.1.50:9100")).andExpect(status().isCreated()));
    var queued = body(post(cashier, "/api/v1/bills/" + bill.get("id").asText() + "/print", Map.of()).andExpect(status().isOk()).andReturn());
    assertEquals("JOB", queued.get("mode").asText());

    var jobs = body(agentCall(token, "/api/v1/agent/poll", null).andExpect(status().isOk()).andReturn());
    assertEquals(1, jobs.size()); assertEquals(queued.get("jobId").asText(), jobs.get(0).get("jobId").asText()); assertEquals("tcp://192.168.1.50:9100", jobs.get(0).get("address").asText());
    assertTrue(java.util.Base64.getDecoder().decode(jobs.get(0).get("payload").asText()).length > 100);
    assertEquals(0, body(agentCall(token, "/api/v1/agent/poll", null).andReturn()).size());       // claimed, not handed out twice
    var job = jobs.get(0).get("jobId").asText();
    agentCall(token, "/api/v1/agent/jobs/" + job + "/result", Map.of("ok", false, "error", "Printer offline")).andExpect(status().isNoContent());
    var again = body(agentCall(token, "/api/v1/agent/poll", null).andReturn());                    // a failure puts it back in the queue
    assertEquals(1, again.size()); assertEquals(2, again.get(0).get("attempt").asInt());
    agentCall(token, "/api/v1/agent/jobs/" + job + "/result", Map.of("ok", true)).andExpect(status().isNoContent());
    agentCall(token, "/api/v1/agent/jobs/" + job + "/result", Map.of("ok", true)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("JOB_NOT_CLAIMED"));
    assertEquals("PRINTED", jdbc.queryForObject("select status from print_jobs where id=?", String.class, UUID.fromString(job)));

    // five failures end as FAILED and the owner can retry
    var q2 = body(post(cashier, "/api/v1/bills/" + bill.get("id").asText() + "/print", Map.of("duplicate", true)).andReturn()).get("jobId").asText();
    for (int i = 1; i <= 5; i++) { assertEquals(1, body(agentCall(token, "/api/v1/agent/poll", null).andReturn()).size(), "attempt " + i); agentCall(token, "/api/v1/agent/jobs/" + q2 + "/result", Map.of("ok", false)).andExpect(status().isNoContent()); }
    assertEquals("FAILED", jdbc.queryForObject("select status from print_jobs where id=?", String.class, UUID.fromString(q2)));
    assertEquals(0, body(agentCall(token, "/api/v1/agent/poll", null).andReturn()).size());
    var shown = body(get(a, "/api/v1/print-jobs?outletId=" + a.outlet()).andExpect(status().isOk()).andReturn());
    assertEquals(2, shown.size()); assertEquals("FAILED", shown.get(0).get("status").asText()); assertEquals("Printing failed", shown.get(0).get("lastError").asText());
    post(cashier, "/api/v1/print-jobs/" + q2 + "/retry", Map.of()).andExpect(status().isForbidden());
    post(a, "/api/v1/print-jobs/" + q2 + "/retry", Map.of()).andExpect(status().isNoContent());
    post(a, "/api/v1/print-jobs/" + q2 + "/retry", Map.of()).andExpect(status().isConflict());
    assertEquals(1, body(agentCall(token, "/api/v1/agent/poll", null).andReturn()).size());

    // a kitchen ticket is queued the moment the order is sent
    id(post(a, "/api/v1/printers", Map.of("outletId", a.outlet(), "name", "Kitchen", "purpose", "KOT", "paperWidthMm", "80", "connection", "AGENT", "agentId", agentId, "deviceAddress", "tcp://192.168.1.51:9100")).andExpect(status().isCreated()));
    var o2 = takeaway(a); add(a, o2, f.itemA(), "1"); post(a, "/api/v1/orders/" + o2 + "/kots", Map.of()).andExpect(status().isCreated());
    assertEquals(1, jdbc.queryForObject("select count(*) from print_jobs where doc_type='KOT' and status='PENDING' and outlet_id=?", Integer.class, a.outlet()));

    // a switched-off agent is refused
    patch(a, "/api/v1/print-agents/" + agentId, Map.of("active", false)).andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
    agentCall(token, "/api/v1/agent/poll", null).andExpect(status().isUnauthorized());
  }

  @Test void cashierPaymentsReportSplitsCollectionsByWhoTookThemAndMethod() throws Exception {
    var f = fixture(); var a = f.a(); var cashier = staff(a, "CASHIER");
    var b1 = body(post(a, "/api/v1/orders/" + v1Order(f) + "/bills", Map.of()).andExpect(status().isCreated()).andReturn());
    post(a, "/api/v1/bills/" + b1.get("id").asText() + "/payments", Map.of("method", "CASH", "amount", b1.get("grandTotal").asText())).andExpect(status().isCreated());
    var b2 = body(post(a, "/api/v1/orders/" + v1Order(f) + "/bills", Map.of()).andExpect(status().isCreated()).andReturn());
    post(cashier, "/api/v1/bills/" + b2.get("id").asText() + "/payments", Map.of("method", "CARD", "amount", b2.get("grandTotal").asText())).andExpect(status().isCreated());
    var rows = body(get(a, reports(f, "cashier-payments")).andExpect(status().isOk()).andReturn());
    assertEquals(2, rows.size());
    var methods = new java.util.TreeSet<String>(); rows.forEach(r -> { methods.add(r.get("method").asText()); assertEquals(1, r.get("payments").asInt()); assertFalse(r.get("cashier").asText().isBlank()); });
    assertEquals(java.util.Set.of("CARD", "CASH"), methods);
    var csv = get(a, "/api/v1/reports/cashier-payments/export?outletId=" + a.outlet()).andReturn().getResponse().getContentAsString();
    get(cashier, reports(f, "cashier-payments")).andExpect(status().isForbidden());
    assertTrue(csv.contains("Cashier,Method,Payments,Amount"));
  }
}
