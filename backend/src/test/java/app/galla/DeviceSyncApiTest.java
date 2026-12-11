package app.galla;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** What a counter did while offline reaches the server once, whatever happens on the way. */
class DeviceSyncApiTest extends TenantApiBase {
  record Term(Acct a, String key, UUID id) {}
  record Menu(UUID curry, UUID tax) {}
  private int seq = 0;

  private Term terminal(Acct a, String series) throws Exception {
    var created = body(post(a, "/api/v1/devices", Map.of("outletId", a.outlet(), "name", "Counter " + series, "seriesCode", series)).andExpect(status().isCreated()).andReturn());
    var paired = body(mvc.perform(MockMvcRequestBuilders.post("/api/v1/devices/pair").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("pairingCode", created.get("pairingCode").asText())))).andExpect(status().isOk()).andReturn());
    return new Term(a, paired.get("deviceKey").asText(), UUID.fromString(created.get("id").asText()));
  }
  private Menu menu(Acct a) throws Exception {
    var tax = id(post(a, "/api/v1/tax-profiles", Map.of("name", "T5", "components", List.of(Map.of("name", "CGST", "ratePercent", "2.5"), Map.of("name", "SGST", "ratePercent", "2.5")))).andExpect(status().isCreated()));
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Mains")).andExpect(status().isCreated()));
    var curry = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Curry", "basePrice", "100")).andExpect(status().isCreated()));
    jdbc.update("update menu_items set tax_profile_id=? where id=?", tax, curry);
    return new Menu(curry, tax);
  }
  private Map<String, Object> item(UUID id, Menu m, String qty, String price, UUID kot) {
    var i = new LinkedHashMap<String, Object>(); i.put("id", id); i.put("menuItemId", m.curry()); i.put("name", "Curry"); i.put("quantity", qty); i.put("unitPrice", price); i.put("listUnitPrice", price); i.put("kotId", kot);
    i.put("taxProfileId", m.tax()); i.put("modifiers", List.of()); i.put("createdAt", "2026-12-09T06:00:00Z"); return i;
  }
  private Map<String, Object> bill(UUID id, UUID itemId, String series, int n, String grand, boolean paid) {
    var line = Map.<String, Object>ofEntries(Map.entry("lineNo", 1), Map.entry("type", "ITEM"), Map.entry("orderItemId", itemId), Map.entry("name", "Curry"), Map.entry("quantity", "2"), Map.entry("unitPrice", "100"), Map.entry("gross", "200"),
        Map.entry("discount", "0"), Map.entry("taxable", "200"), Map.entry("tax", "10"), Map.entry("total", "210"), Map.entry("taxes", List.of(Map.of("name", "CGST", "ratePercent", "2.5", "amount", "5.00"), Map.of("name", "SGST", "ratePercent", "2.5", "amount", "5.00"))));
    var b = new LinkedHashMap<String, Object>(); b.put("id", id); b.put("series", series); b.put("fiscalYear", "2026-27"); b.put("seq", n); b.put("billNumber", String.format("%s-2026-27-%06d", series, n)); b.put("pricesIncludeTax", false);
    b.put("subtotal", "200"); b.put("discountTotal", "0"); b.put("serviceChargeTotal", "0"); b.put("taxTotal", "10"); b.put("totalBeforeRoundOff", "210"); b.put("roundOff", "0"); b.put("grandTotal", grand);
    b.put("generatedAt", "2026-12-09T06:02:00Z"); b.put("lines", List.of(line));
    b.put("payments", paid ? List.of(Map.of("id", UUID.randomUUID(), "method", "CASH", "amount", grand, "tendered", "500", "change", "290", "createdAt", "2026-12-09T06:03:00Z")) : List.of());
    return b;
  }
  private Map<String, Object> doc(UUID order, int no, List<Map<String, Object>> items, List<Map<String, Object>> kots, List<Map<String, Object>> bills) {
    var d = new LinkedHashMap<String, Object>(); d.put("id", order); d.put("deviceOrderNo", no); d.put("orderType", "TAKEAWAY"); d.put("businessDate", "2026-12-09"); d.put("createdAt", "2026-12-09T06:00:00Z");
    d.put("items", items); d.put("kots", kots); d.put("bills", bills); return d;
  }
  private Map<String, Object> cmd(UUID commandId, UUID order, Object payload) {
    var c = new LinkedHashMap<String, Object>(); c.put("commandId", commandId); c.put("deviceSeq", ++seq); c.put("type", "ORDER_SYNC"); c.put("schemaVersion", 1); c.put("aggregateId", order); c.put("clientCreatedAt", java.time.Instant.now().toString()); c.put("payload", payload); return c;
  }
  private ResultActions push(Acct a, String key, Object... commands) throws Exception {
    var rq = MockMvcRequestBuilders.post("/api/v1/sync/push").header("Authorization", "Bearer " + a.token()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("commands", List.of(commands))));
    if (key != null) rq.header("X-Device-Key", key);
    return mvc.perform(rq);
  }
  private ResultActions push(Term t, Object... commands) throws Exception { return push(t.a(), t.key(), commands); }
  private Map<String, Object> kot(UUID id, int no) { return Map.of("id", id, "deviceKotNo", no, "sentAt", "2026-12-09T06:01:00Z"); }
  private int count(String sql, Object... args) { return jdbc.queryForObject(sql, Integer.class, args); }

  @Test void aCompletedOfflineOrderIsStoredOnceWithItsOwnNumbers() throws Exception {
    var a = register(); var t = terminal(a, "C"); var m = menu(a);
    UUID order = UUID.randomUUID(), line = UUID.randomUUID(), kot = UUID.randomUUID(), bill = UUID.randomUUID(), c1 = UUID.randomUUID();
    var d = doc(order, 1, List.of(item(line, m, "2", "100", kot)), List.of(kot(kot, 1)), List.of(bill(bill, line, "C", 1, "210", true)));
    push(t, cmd(c1, order, d)).andExpect(status().isOk()).andExpect(jsonPath("$.results[0].result").value("APPLIED")).andExpect(jsonPath("$.results[0].serverOrderNo").value(1)).andExpect(jsonPath("$.results[0].conflicts", hasSize(0)));
    assertEquals(1, count("select count(*) from orders where id=? and offline_created and device_order_no=1 and status='PAID' and origin_device_id=?", order, t.id()));
    assertEquals(1, count("select count(*) from kots where order_id=? and device_kot_no=1 and kot_no=1 and offline_created", order));
    assertEquals(1, count("select count(*) from order_items where id=? and kot_id=?", line, kot));
    assertEquals(1, count("select count(*) from bills where id=? and bill_number='C-2026-27-000001' and series='C' and status='PAID' and amount_paid=210 and offline_created", bill));
    assertEquals(1, count("select count(*) from payments where bill_id=? and status='SUCCESS' and amount=210 and change_amount=290", bill));
    assertEquals(2, count("select count(*) from bill_line_taxes t join bill_lines l on l.id=t.bill_line_id where l.bill_id=? and t.tax_amount=5", bill));
    assertEquals(1, count("select count(*) from audit_logs where tenant_id=? and action='OFFLINE_ORDER_SYNCED'", a.tenant()));
    get(a, "/api/v1/orders/" + order).andExpect(status().isOk()).andExpect(jsonPath("$.order.status").value("PAID")).andExpect(jsonPath("$.order.deviceOrderNo").value("C-1")).andExpect(jsonPath("$.order.needsAttention").value(false));
  }
  @Test void sendingTheSameCommandAgainChangesNothing() throws Exception {
    var a = register(); var t = terminal(a, "C"); var m = menu(a);
    UUID order = UUID.randomUUID(), line = UUID.randomUUID(), kot = UUID.randomUUID(), bill = UUID.randomUUID(), c1 = UUID.randomUUID();
    var c = cmd(c1, order, doc(order, 1, List.of(item(line, m, "2", "100", kot)), List.of(kot(kot, 1)), List.of(bill(bill, line, "C", 1, "210", true))));
    push(t, c).andExpect(jsonPath("$.results[0].result").value("APPLIED"));
    push(t, c).andExpect(jsonPath("$.results[0].result").value("DUPLICATE")).andExpect(jsonPath("$.results[0].serverOrderNo").value(1));
    assertEquals(1, count("select count(*) from orders where tenant_id=?", a.tenant())); assertEquals(1, count("select count(*) from payments where tenant_id=?", a.tenant()));
    assertEquals(1, count("select count(*) from sync_commands where tenant_id=?", a.tenant()));
  }
  @Test void anOrderThatGrowsIsMergedNotDuplicated() throws Exception {
    var a = register(); var t = terminal(a, "C"); var m = menu(a);
    UUID order = UUID.randomUUID(), line = UUID.randomUUID(), kot = UUID.randomUUID(), bill = UUID.randomUUID();
    push(t, cmd(UUID.randomUUID(), order, doc(order, 1, List.of(item(line, m, "2", "100", kot)), List.of(kot(kot, 1)), List.of()))).andExpect(jsonPath("$.results[0].result").value("APPLIED"));
    assertEquals(1, count("select count(*) from orders where id=? and status='OPEN'", order));
    var billDoc = bill(bill, line, "C", 1, "210", true);
    push(t, cmd(UUID.randomUUID(), order, doc(order, 1, List.of(item(line, m, "2", "100", kot)), List.of(kot(kot, 1)), List.of(billDoc)))).andExpect(jsonPath("$.results[0].result").value("APPLIED")).andExpect(jsonPath("$.results[0].serverOrderNo").value(1));
    assertEquals(1, count("select count(*) from order_items where order_id=?", order)); assertEquals(1, count("select count(*) from kots where order_id=?", order)); assertEquals(1, count("select count(*) from orders where id=? and status='PAID'", order));
    // a part payment first, the rest later
    UUID o2 = UUID.randomUUID(), l2 = UUID.randomUUID(), b2 = UUID.randomUUID(); var half = bill(b2, l2, "C", 2, "210", false);
    push(t, cmd(UUID.randomUUID(), o2, doc(o2, 2, List.of(item(l2, m, "2", "100", null)), List.of(), List.of(half)))).andExpect(jsonPath("$.results[0].result").value("APPLIED"));
    assertEquals(1, count("select count(*) from bills where id=? and status='GENERATED' and amount_paid=0", b2)); assertEquals(1, count("select count(*) from orders where id=? and status='BILLED'", o2));
    var p1 = Map.of("id", UUID.randomUUID(), "method", "CASH", "amount", "100", "createdAt", "2026-12-09T06:05:00Z"); var p2 = Map.of("id", UUID.randomUUID(), "method", "CARD", "amount", "110", "createdAt", "2026-12-09T06:06:00Z");
    var paid = new LinkedHashMap<>(half); paid.put("payments", List.of(p1));
    push(t, cmd(UUID.randomUUID(), o2, doc(o2, 2, List.of(item(l2, m, "2", "100", null)), List.of(), List.of(paid)))).andExpect(jsonPath("$.results[0].result").value("APPLIED"));
    assertEquals(1, count("select count(*) from bills where id=? and status='GENERATED' and amount_paid=100", b2));
    var paid2 = new LinkedHashMap<>(half); paid2.put("payments", List.of(p1, p2));
    push(t, cmd(UUID.randomUUID(), o2, doc(o2, 2, List.of(item(l2, m, "2", "100", null)), List.of(), List.of(paid2)))).andExpect(jsonPath("$.results[0].result").value("APPLIED"));
    assertEquals(1, count("select count(*) from bills where id=? and status='PAID' and amount_paid=210", b2)); assertEquals(2, count("select count(*) from payments where bill_id=?", b2)); assertEquals(1, count("select count(*) from orders where id=? and status='PAID'", o2));
  }
  @Test void aBillThatDoesNotAddUpIsKeptAndFlaggedCritical() throws Exception {
    var a = register(); var t = terminal(a, "C"); var m = menu(a);
    UUID order = UUID.randomUUID(), line = UUID.randomUUID(), bill = UUID.randomUUID();
    push(t, cmd(UUID.randomUUID(), order, doc(order, 1, List.of(item(line, m, "2", "100", null)), List.of(), List.of(bill(bill, line, "C", 1, "999", false)))))
        .andExpect(jsonPath("$.results[0].result").value("CONFLICT_FLAGGED")).andExpect(jsonPath("$.results[0].conflicts[0]").value("CALC_MISMATCH"));
    assertEquals(1, count("select count(*) from bills where id=? and grand_total=999", bill));
    assertEquals(1, count("select count(*) from sync_conflicts where bill_id=? and conflict_type='CALC_MISMATCH' and severity='CRITICAL' and status='OPEN'", bill));
  }
  @Test void aPriceThatChangedOrAnItemSwitchedOffIsOnlyInformation() throws Exception {
    var a = register(); var t = terminal(a, "C"); var m = menu(a);
    UUID order = UUID.randomUUID(), line = UUID.randomUUID();
    jdbc.update("update menu_items set active=false where id=?", m.curry());
    push(t, cmd(UUID.randomUUID(), order, doc(order, 1, List.of(item(line, m, "1", "90", null)), List.of(), List.of()))).andExpect(jsonPath("$.results[0].result").value("CONFLICT_FLAGGED"));
    assertEquals(1, count("select count(*) from sync_conflicts where order_id=? and conflict_type='PRICE_CHANGED' and severity='INFO'", order));
    assertEquals(1, count("select count(*) from sync_conflicts where order_id=? and conflict_type='ITEM_INACTIVE'", order));
  }
  @Test void twoOfflineOrdersOnOneTableAreBothKeptAndTheLaterIsFlagged() throws Exception {
    var a = register(); var t = terminal(a, "C"); var m = menu(a);
    var area = id(post(a, "/api/v1/floor/areas", Map.of("outletId", a.outlet(), "name", "Hall")).andExpect(status().isCreated()));
    var table = id(post(a, "/api/v1/floor/tables", Map.of("outletId", a.outlet(), "areaId", area, "name", "T1")).andExpect(status().isCreated()));
    UUID o1 = UUID.randomUUID(), o2 = UUID.randomUUID();
    var d1 = doc(o1, 1, List.of(item(UUID.randomUUID(), m, "1", "100", null)), List.of(), List.of()); d1.put("orderType", "DINE_IN"); d1.put("tableId", table);
    var d2 = doc(o2, 2, List.of(item(UUID.randomUUID(), m, "1", "100", null)), List.of(), List.of()); d2.put("orderType", "DINE_IN"); d2.put("tableId", table); d2.put("createdAt", "2026-12-09T06:30:00Z");
    push(t, cmd(UUID.randomUUID(), o2, d2)).andExpect(jsonPath("$.results[0].result").value("APPLIED"));
    push(t, cmd(UUID.randomUUID(), o1, d1)).andExpect(jsonPath("$.results[0].result").value("CONFLICT_FLAGGED")).andExpect(jsonPath("$.results[0].conflicts[0]").value("TABLE_CONFLICT"));
    assertEquals(2, count("select count(*) from orders where table_id=?", table));
    assertEquals(1, count("select count(*) from orders where id=? and needs_attention", o2)); assertEquals(0, count("select count(*) from orders where id=? and needs_attention", o1));
  }
  @Test void protocolViolationsAreRejectedButTheirPayloadIsKept() throws Exception {
    var a = register(); var t = terminal(a, "C"); var m = menu(a);
    UUID order = UUID.randomUUID(), line = UUID.randomUUID();
    var wrongSeries = cmd(UUID.randomUUID(), order, doc(order, 1, List.of(item(line, m, "2", "100", null)), List.of(), List.of(bill(UUID.randomUUID(), line, "D", 1, "210", false))));
    push(t, wrongSeries).andExpect(jsonPath("$.results[0].result").value("REJECTED")).andExpect(jsonPath("$.results[0].error").value("SERIES_MISMATCH"));
    assertEquals(0, count("select count(*) from orders where tenant_id=?", a.tenant()));
    assertEquals(1, count("select count(*) from sync_commands where tenant_id=? and status='REJECTED' and error_code='SERIES_MISMATCH'", a.tenant()));
    var badNumber = bill(UUID.randomUUID(), line, "C", 1, "210", false); badNumber.put("billNumber", "C-2026-27-1");
    push(t, cmd(UUID.randomUUID(), order, doc(order, 1, List.of(item(line, m, "2", "100", null)), List.of(), List.of(badNumber)))).andExpect(jsonPath("$.results[0].error").value("BILL_NUMBER_MALFORMED"));
    var wrongType = cmd(UUID.randomUUID(), order, Map.of()); wrongType.put("type", "SHIFT_OPEN");
    push(t, wrongType).andExpect(jsonPath("$.results[0].error").value("UNSUPPORTED_COMMAND_TYPE"));
    var wrongVersion = cmd(UUID.randomUUID(), order, Map.of()); wrongVersion.put("schemaVersion", 9);
    push(t, wrongVersion).andExpect(jsonPath("$.results[0].error").value("UNSUPPORTED_SCHEMA_VERSION"));
    push(t, cmd(UUID.randomUUID(), order, Map.of("junk", true))).andExpect(jsonPath("$.results[0].error").value("PAYLOAD_INVALID"));
    var upi = bill(UUID.randomUUID(), line, "C", 1, "210", true); ((List<Map<String, Object>>) (List<?>) upi.get("payments")).size();
    var bad = new LinkedHashMap<String, Object>(upi); bad.put("payments", List.of(Map.of("id", UUID.randomUUID(), "method", "WALLET", "amount", "210", "createdAt", "2026-12-09T06:03:00Z")));
    push(t, cmd(UUID.randomUUID(), order, doc(order, 1, List.of(item(line, m, "2", "100", null)), List.of(), List.of(bad)))).andExpect(jsonPath("$.results[0].error").value("PAYMENT_METHOD_INVALID"));
    get(a, "/api/v1/sync/commands?outletId=" + a.outlet() + "&status=REJECTED").andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(6))).andExpect(jsonPath("$[0].payload").isNotEmpty());
  }
  @Test void aUpiPaymentNeedsTheRestaurantsOwnAccountAndIsStoredWithIt() throws Exception {
    var a = register(); var t = terminal(a, "C"); var m = menu(a); UUID order = UUID.randomUUID(), line = UUID.randomUUID();
    var acct = body(post(a, "/api/v1/payment-accounts", Map.of("outletId", a.outlet(), "label", "Counter UPI", "vpa", "shop@okbank", "payeeName", "Shop")).andExpect(status().isCreated()).andReturn()).get("id").asText();
    get(a, "/api/v1/sync/billing-pack?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.paymentAccounts[0].vpa").value("shop@okbank")).andExpect(jsonPath("$.paymentAccounts[0].id").value(acct));
    UUID bill = UUID.randomUUID(); var b = bill(bill, line, "C", 1, "210", false);
    UUID payId = UUID.randomUUID();
    b.put("payments", List.of(new LinkedHashMap<>(Map.of("id", payId, "method", "UPI", "amount", "210", "reference", "UTR123", "createdAt", "2026-12-09T06:03:00Z", "paymentAccountId", UUID.randomUUID()))));
    push(t, cmd(UUID.randomUUID(), order, doc(order, 1, List.of(item(line, m, "2", "100", null)), List.of(), List.of(b)))).andExpect(jsonPath("$.results[0].error").value("PAYMENT_ACCOUNT_INVALID"));
    var noAccount = bill(UUID.randomUUID(), line, "C", 1, "210", false); noAccount.put("payments", List.of(Map.of("id", UUID.randomUUID(), "method", "UPI", "amount", "210", "createdAt", "2026-12-09T06:03:00Z")));
    push(t, cmd(UUID.randomUUID(), order, doc(order, 1, List.of(item(line, m, "2", "100", null)), List.of(), List.of(noAccount)))).andExpect(jsonPath("$.results[0].error").value("PAYMENT_ACCOUNT_INVALID"));
    var cashWithAccount = bill(UUID.randomUUID(), line, "C", 1, "210", false); cashWithAccount.put("payments", List.of(Map.of("id", UUID.randomUUID(), "method", "CASH", "amount", "210", "createdAt", "2026-12-09T06:03:00Z", "paymentAccountId", UUID.fromString(acct))));
    push(t, cmd(UUID.randomUUID(), order, doc(order, 1, List.of(item(line, m, "2", "100", null)), List.of(), List.of(cashWithAccount)))).andExpect(jsonPath("$.results[0].error").value("PAYLOAD_INVALID"));
    b.put("payments", List.of(new LinkedHashMap<>(Map.of("id", payId, "method", "UPI", "amount", "210", "reference", "UTR123", "createdAt", "2026-12-09T06:03:00Z", "paymentAccountId", UUID.fromString(acct)))));
    push(t, cmd(UUID.randomUUID(), order, doc(order, 1, List.of(item(line, m, "2", "100", null)), List.of(), List.of(b)))).andExpect(jsonPath("$.results[0].result").value("APPLIED"));
    assertEquals(1, count("select count(*) from payments where id=? and method='UPI' and status='SUCCESS' and reference='UTR123' and payment_account_id=?", payId, UUID.fromString(acct)));
    assertEquals(1, count("select count(*) from bills where id=? and status='PAID'", bill));
  }
  @Test void theSameCommandIdWithAnotherPayloadIsRefused() throws Exception {
    var a = register(); var t = terminal(a, "C"); var m = menu(a); UUID order = UUID.randomUUID(), c1 = UUID.randomUUID();
    push(t, cmd(c1, order, doc(order, 1, List.of(item(UUID.randomUUID(), m, "1", "100", null)), List.of(), List.of()))).andExpect(jsonPath("$.results[0].result").value("APPLIED"));
    var other = doc(order, 1, List.of(item(UUID.randomUUID(), m, "5", "100", null)), List.of(), List.of());
    push(t, cmd(c1, order, other)).andExpect(jsonPath("$.results[0].result").value("REJECTED")).andExpect(jsonPath("$.results[0].error").value("COMMAND_ID_REUSED"));
    assertEquals(1, count("select count(*) from order_items where order_id=?", order));
  }
  @Test void aTerminalNeedsItsOwnKeyAndAKeyOfThisRestaurant() throws Exception {
    var a = register(); var b = register(); var t = terminal(a, "C"); var m = menu(a); UUID order = UUID.randomUUID();
    var c = cmd(UUID.randomUUID(), order, doc(order, 1, List.of(item(UUID.randomUUID(), m, "1", "100", null)), List.of(), List.of()));
    push(a, null, c).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("DEVICE_NOT_PAIRED"));
    push(a, "galla_dev_nonsense", c).andExpect(status().isForbidden());
    push(b, t.key(), c).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("DEVICE_NOT_PAIRED"));
    post(a, "/api/v1/devices/" + t.id() + "/revoke", Map.of()).andExpect(status().isOk());
    push(t, c).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("DEVICE_REVOKED"));
    assertEquals(0, count("select count(*) from orders where tenant_id=?", a.tenant()));
  }
  @Test void atMostFiftyCommandsAtATime() throws Exception {
    var a = register(); var t = terminal(a, "C"); var many = new ArrayList<Object>();
    for (int i = 0; i < 51; i++) many.add(cmd(UUID.randomUUID(), UUID.randomUUID(), Map.of()));
    push(t, many.toArray()).andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.code").value("SYNC_BATCH_TOO_LARGE"));
  }
  @Test void ownerAndManagerSeeConflictsAndMarkThemHandled() throws Exception {
    var a = register(); var t = terminal(a, "C"); var m = menu(a); UUID order = UUID.randomUUID(), line = UUID.randomUUID();
    push(t, cmd(UUID.randomUUID(), order, doc(order, 1, List.of(item(line, m, "2", "100", null)), List.of(), List.of(bill(UUID.randomUUID(), line, "C", 1, "999", false))))).andExpect(jsonPath("$.results[0].result").value("CONFLICT_FLAGGED"));
    var list = body(get(a, "/api/v1/sync/conflicts?outletId=" + a.outlet() + "&status=OPEN").andExpect(status().isOk()).andReturn());
    assertEquals(1, list.size()); assertEquals("CALC_MISMATCH", list.get(0).get("type").asText()); assertEquals("C-2026-27-000001", list.get(0).get("billNumber").asText()); assertEquals("Counter C", list.get(0).get("deviceName").asText());
    var cid = list.get(0).get("id").asText(); var cashier = staff(a, "CASHIER"); var mgr = staff(a, "MANAGER");
    get(cashier, "/api/v1/sync/conflicts?outletId=" + a.outlet()).andExpect(status().isForbidden());
    post(mgr, "/api/v1/sync/conflicts/" + cid + "/resolve", Map.of("note", "ok")).andExpect(status().isUnprocessableEntity());
    post(mgr, "/api/v1/sync/conflicts/" + cid + "/resolve", Map.of("note", "Checked with the cashier")).andExpect(status().isNoContent());
    post(a, "/api/v1/sync/conflicts/" + cid + "/resolve", Map.of("note", "Checked again")).andExpect(status().isConflict());
    assertEquals(0, body(get(a, "/api/v1/sync/conflicts?outletId=" + a.outlet() + "&status=OPEN").andReturn()).size());
    get(mgr, "/api/v1/sync/commands?outletId=" + a.outlet()).andExpect(status().isForbidden());
  }
  @Test void aRejectedCommandCanBeRetriedAfterTheCauseIsFixed() throws Exception {
    var a = register(); var t = terminal(a, "C"); var m = menu(a); UUID order = UUID.randomUUID(), ghost = UUID.randomUUID();
    var unknown = new Menu(ghost, m.tax());
    push(t, cmd(UUID.randomUUID(), order, doc(order, 1, List.of(item(UUID.randomUUID(), unknown, "1", "100", null)), List.of(), List.of()))).andExpect(jsonPath("$.results[0].error").value("MENU_ITEM_UNKNOWN"));
    assertEquals(0, count("select count(*) from orders where id=?", order));
    var rejected = body(get(a, "/api/v1/sync/commands?outletId=" + a.outlet() + "&status=REJECTED").andReturn()); var rid = rejected.get(0).get("id").asText();
    post(a, "/api/v1/sync/commands/" + rid + "/retry", Map.of()).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("MENU_ITEM_UNKNOWN"));
    jdbc.update("insert into menu_items(id,tenant_id,outlet_id,category_id,name,base_price) select ?, tenant_id, outlet_id, category_id, 'Back again', 100 from menu_items where id=?", ghost, m.curry());
    post(a, "/api/v1/sync/commands/" + rid + "/retry", Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.result").value(anyOf(is("APPLIED"), is("CONFLICT_FLAGGED"))));
    assertEquals(1, count("select count(*) from orders where id=?", order)); assertEquals(0, count("select count(*) from sync_commands where tenant_id=? and status='REJECTED'", a.tenant()));
    post(a, "/api/v1/sync/commands/" + rid + "/retry", Map.of()).andExpect(status().isConflict());
  }

  // ---------------------------------------------------------------- numbers, flags, switched-off terminals, settings
  private Map<String, Object> orderWith(Term t, Menu m, int no, int seq, UUID order) throws Exception {
    UUID line = UUID.randomUUID();
    return doc(order, no, List.of(item(line, m, "2", "100", null)), List.of(), List.of(bill(UUID.randomUUID(), line, "C", seq, "210", true)));
  }
  private void send(Term t, Menu m, int no, int seq, String result) throws Exception {
    UUID o = UUID.randomUUID(); push(t, cmd(UUID.randomUUID(), o, orderWith(t, m, no, seq, o))).andExpect(jsonPath("$.results[0].result").value(result));
  }

  @Test void aSkippedBillNumberOpensAGapThatClosesWhenTheNumbersArrive() throws Exception {
    var a = register(); var t = terminal(a, "C"); var m = menu(a);
    send(t, m, 1, 1, "APPLIED");
    send(t, m, 4, 4, "CONFLICT_FLAGGED");
    var open = body(get(a, "/api/v1/sync/gaps?outletId=" + a.outlet() + "&status=OPEN").andExpect(status().isOk()).andReturn());
    assertEquals(1, open.size()); assertEquals(2, open.get(0).get("fromSeq").asInt()); assertEquals(3, open.get(0).get("toSeq").asInt()); assertEquals("Counter C", open.get(0).get("deviceName").asText()); assertEquals("NOT_YET_SYNCED", open.get(0).get("cause").asText());
    assertEquals(1, count("select count(*) from sync_conflicts where tenant_id=? and conflict_type='NUMBER_GAP'", a.tenant()));
    send(t, m, 2, 2, "APPLIED");
    var left = body(get(a, "/api/v1/sync/gaps?outletId=" + a.outlet() + "&status=OPEN").andReturn()); assertEquals(1, left.size()); assertEquals(3, left.get(0).get("fromSeq").asInt()); assertEquals(3, left.get(0).get("toSeq").asInt());
    send(t, m, 3, 3, "APPLIED");
    assertEquals(0, body(get(a, "/api/v1/sync/gaps?outletId=" + a.outlet() + "&status=OPEN").andReturn()).size());
    assertEquals(1, count("select count(*) from bill_number_gaps where tenant_id=? and status='FILLED' and filled_at is not null", a.tenant()));
    assertEquals(4, count("select last_no from bill_counters where outlet_id=? and series='C'", a.outlet()));
  }
  @Test void aNumberInTheMiddleOfAGapSplitsIt() throws Exception {
    var a = register(); var t = terminal(a, "C"); var m = menu(a);
    send(t, m, 1, 1, "APPLIED"); send(t, m, 6, 6, "CONFLICT_FLAGGED"); send(t, m, 3, 3, "APPLIED");
    var open = body(get(a, "/api/v1/sync/gaps?outletId=" + a.outlet() + "&status=OPEN").andReturn());
    assertEquals(2, open.size()); assertEquals("2-2", open.get(0).get("fromSeq").asInt() + "-" + open.get(0).get("toSeq").asInt()); assertEquals("4-5", open.get(1).get("fromSeq").asInt() + "-" + open.get(1).get("toSeq").asInt());
  }
  @Test void onlyTheOwnerExplainsAGapAndALateNumberInsideItIsFlagged() throws Exception {
    var a = register(); var t = terminal(a, "C"); var m = menu(a); send(t, m, 1, 1, "APPLIED"); send(t, m, 3, 3, "CONFLICT_FLAGGED");
    var gap = body(get(a, "/api/v1/sync/gaps?outletId=" + a.outlet() + "&status=OPEN").andReturn()).get(0).get("id").asText(); var mgr = staff(a, "MANAGER");
    get(mgr, "/api/v1/sync/gaps?outletId=" + a.outlet()).andExpect(status().isOk());
    post(mgr, "/api/v1/sync/gaps/" + gap + "/explain", Map.of("explanation", "Torn slip")).andExpect(status().isForbidden());
    post(a, "/api/v1/sync/gaps/" + gap + "/explain", Map.of("explanation", "no")).andExpect(status().isUnprocessableEntity());
    post(a, "/api/v1/sync/gaps/" + gap + "/explain", Map.of("explanation", "Slip 2 was torn and voided on paper")).andExpect(status().isNoContent());
    post(a, "/api/v1/sync/gaps/" + gap + "/explain", Map.of("explanation", "Slip 2 was torn again")).andExpect(status().isConflict());
    assertEquals(1, count("select count(*) from audit_logs where tenant_id=? and action='BILL_GAP_EXPLAINED'", a.tenant()));
    send(t, m, 2, 2, "CONFLICT_FLAGGED");
    assertEquals(2, count("select count(*) from sync_conflicts where tenant_id=? and conflict_type='NUMBER_GAP'", a.tenant()));
  }
  @Test void aCounterClockFarFromTheServerIsFlagged() throws Exception {
    var a = register(); var t = terminal(a, "C"); var m = menu(a); UUID o = UUID.randomUUID(); var c = cmd(UUID.randomUUID(), o, orderWith(t, m, 1, 1, o)); c.put("clientCreatedAt", java.time.Instant.now().minusSeconds(7200).toString());
    push(t, c).andExpect(jsonPath("$.results[0].conflicts[0]").value("CLOCK_SKEW"));
    assertEquals(1, count("select count(*) from sync_conflicts where order_id=? and conflict_type='CLOCK_SKEW' and severity='WARN'", o));
  }
  @Test void aBillByASwitchedOffCashierAndABillForAClosedDayAreFlagged() throws Exception {
    var a = register(); var t = terminal(a, "C"); var m = menu(a); var cashier = staff(a, "CASHIER");
    jdbc.update("update users set status='DISABLED' where id=?", cashier.user());
    jdbc.update("insert into day_closings(tenant_id,outlet_id,business_date,status,closed_at) values (?,?,date '2026-12-09','CLOSED',now())", a.tenant(), a.outlet());
    UUID o = UUID.randomUUID(), line = UUID.randomUUID(); var b = bill(UUID.randomUUID(), line, "C", 1, "210", true); b.put("userId", cashier.user());
    push(t, cmd(UUID.randomUUID(), o, doc(o, 1, List.of(item(line, m, "2", "100", null)), List.of(), List.of(b)))).andExpect(jsonPath("$.results[0].result").value("CONFLICT_FLAGGED"));
    assertEquals(1, count("select count(*) from sync_conflicts where order_id=? and conflict_type='USER_DEACTIVATED'", o)); assertEquals(1, count("select count(*) from sync_conflicts where order_id=? and conflict_type='LATE_FOR_CLOSED_DAY'", o));
    get(a, "/api/v1/day-closing/current?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.readiness.criticalDifferences").value(0));
  }
  @Test void aSaleAfterTheSubscriptionEndedIsKeptForLaterAndTakenInOnRetry() throws Exception {
    var a = register(); var t = terminal(a, "C"); var m = menu(a);
    jdbc.update("update subscriptions set trial_ends_at = now() - interval '30 days' where tenant_id=?", a.tenant());
    UUID o = UUID.randomUUID(); var d = orderWith(t, m, 1, 1, o); d.put("createdAt", java.time.Instant.now().toString());
    ((List<Map<String, Object>>) d.get("bills")).get(0).put("generatedAt", java.time.Instant.now().toString());
    try {
      jdbc.update("update platform_settings set value='LOCKED' where key='expired_access_mode'");
      push(t, cmd(UUID.randomUUID(), o, d)).andExpect(status().isPaymentRequired());   // locked mode: the counter keeps the order and tries again later
      jdbc.update("update platform_settings set value='READ_ONLY' where key='expired_access_mode'");
      push(t, cmd(UUID.randomUUID(), o, d)).andExpect(jsonPath("$.results[0].error").value("SUBSCRIPTION_INACTIVE"));   // read-only mode: kept on the server for the owner
      assertEquals(0, count("select count(*) from orders where id=?", o));
      jdbc.update("update subscriptions set trial_ends_at = now() + interval '5 days' where tenant_id=?", a.tenant());
      var rid = body(get(a, "/api/v1/sync/commands?outletId=" + a.outlet() + "&status=REJECTED").andReturn()).get(0).get("id").asText();
      post(a, "/api/v1/sync/commands/" + rid + "/retry", Map.of()).andExpect(status().isOk()); assertEquals(1, count("select count(*) from orders where id=?", o));
    } finally { jdbc.update("update platform_settings set value='LOCKED' where key='expired_access_mode'"); }
  }
  @Test void ordersOfASwitchedOffTerminalCanBeTakenInForSevenDays() throws Exception {
    var a = register(); var t = terminal(a, "C"); var m = menu(a);
    post(a, "/api/v1/sync/final/" + t.id(), Map.of("orders", List.of(Map.of("x", 1)))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DEVICE_NOT_REVOKED"));
    post(a, "/api/v1/devices/" + t.id() + "/revoke", Map.of()).andExpect(status().isOk());
    UUID o1 = UUID.randomUUID(), o2 = UUID.randomUUID(), o3 = UUID.randomUUID(); var late = orderWith(t, m, 3, 3, o3); late.put("createdAt", java.time.Instant.now().plusSeconds(3600).toString());
    var ok = orderWith(t, m, 1, 1, o1);
    var res = body(post(a, "/api/v1/sync/final/" + t.id(), Map.of("orders", List.of(ok, late, Map.of("junk", true)))).andExpect(status().isOk()).andReturn()).get("results");
    assertEquals("APPLIED", res.get(0).get("result").asText()); assertEquals("CREATED_AFTER_SWITCH_OFF", res.get(1).get("error").asText()); assertEquals("PAYLOAD_INVALID", res.get(2).get("error").asText());
    assertEquals(1, count("select count(*) from orders where id=?", o1)); assertEquals(0, count("select count(*) from orders where id=?", o3));
    var again = body(post(a, "/api/v1/sync/final/" + t.id(), Map.of("orders", List.of(ok))).andReturn()).get("results"); assertEquals("DUPLICATE", again.get(0).get("result").asText());
    post(staff(a, "MANAGER"), "/api/v1/sync/final/" + t.id(), Map.of("orders", List.of(ok))).andExpect(status().isForbidden());
    jdbc.update("update devices set revoked_at = now() - interval '8 days' where id=?", t.id());
    post(a, "/api/v1/sync/final/" + t.id(), Map.of("orders", List.of(ok))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FINAL_SYNC_WINDOW_PASSED"));
    assertEquals(2, count("select count(*) from audit_logs where tenant_id=? and action='FINAL_SYNC'", a.tenant()));   // the first import and the repeat; the refused calls are not audited
  }
  @Test void pairingAgainContinuesTheNumbersPastAnythingThatMayBePrinted() throws Exception {
    var a = register(); var created = body(post(a, "/api/v1/devices", Map.of("outletId", a.outlet(), "name", "Counter C", "seriesCode", "C")).andReturn());
    var first = body(mvc.perform(MockMvcRequestBuilders.post("/api/v1/devices/pair").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("pairingCode", created.get("pairingCode").asText())))).andExpect(status().isOk()).andReturn());
    assertEquals(0, first.get("resume").size()); assertEquals(0, first.get("syncSeq").asLong()); var m = menu(a); var t = new Term(a, first.get("deviceKey").asText(), UUID.fromString(created.get("id").asText()));
    send(t, m, 1, 1, "APPLIED"); send(t, m, 2, 2, "APPLIED");
    var code = body(post(a, "/api/v1/devices/" + t.id() + "/pairing-code", Map.of()).andExpect(status().isOk()).andReturn()).get("pairingCode").asText();
    var again = body(mvc.perform(MockMvcRequestBuilders.post("/api/v1/devices/pair").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("pairingCode", code)))).andExpect(status().isOk()).andReturn());
    assertEquals(1, again.get("resume").size()); assertEquals(2, again.get("syncSeq").asLong()); assertEquals("2026-27", again.get("resume").get(0).get("fiscalYear").asText()); assertEquals(13, again.get("resume").get(0).get("seq").asInt());
    assertEquals(1, count("select count(*) from bill_number_gaps where outlet_id=? and cause='STORAGE_LOST' and status='OPEN' and from_seq=3 and to_seq=12", a.outlet()));
    assertEquals(1, count("select count(*) from audit_logs where tenant_id=? and action='DEVICE_REPAIRED'", a.tenant()));
  }
  @Test void offlineSettingsCanBeReadByManagersAndChangedOnlyByTheOwner() throws Exception {
    var a = register(); var mgr = staff(a, "MANAGER"); var url = "/api/v1/outlets/" + a.outlet() + "/offline-settings";
    get(mgr, url).andExpect(status().isOk()).andExpect(jsonPath("$.offlineMaxHours").value(72));
    mvc.perform(MockMvcRequestBuilders.put(url).header("Authorization", "Bearer " + mgr.token()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("offlineEnabled", true, "offlineMaxHours", 48)))).andExpect(status().isForbidden());
    mvc.perform(MockMvcRequestBuilders.put(url).header("Authorization", "Bearer " + a.token()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("offlineEnabled", true, "offlineMaxHours", 0)))).andExpect(status().isUnprocessableEntity());
    var t = terminal(a, "C"); var m = menu(a);
    mvc.perform(MockMvcRequestBuilders.put(url).header("Authorization", "Bearer " + a.token()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("offlineEnabled", false, "offlineMaxHours", 48)))).andExpect(status().isOk()).andExpect(jsonPath("$.offlineMaxHours").value(48));
    UUID o = UUID.randomUUID(); push(t, cmd(UUID.randomUUID(), o, orderWith(t, m, 1, 1, o))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OFFLINE_DISABLED"));
    post(a, "/api/v1/devices", Map.of("outletId", a.outlet(), "name", "Another", "seriesCode", "D")).andExpect(status().isConflict());
    assertEquals(1, count("select count(*) from audit_logs where tenant_id=? and action='OFFLINE_SETTINGS_CHANGED'", a.tenant()));
  }
  @Test void guessingPairingCodesIsSlowedDown() throws Exception {
    for (int i = 0; i < 20; i++) mvc.perform(MockMvcRequestBuilders.post("/api/v1/devices/pair").header("CF-Connecting-IP", "198.51.100.77").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("pairingCode", "WRONGCODE" + i)))).andExpect(status().isUnprocessableEntity());
    mvc.perform(MockMvcRequestBuilders.post("/api/v1/devices/pair").header("CF-Connecting-IP", "198.51.100.77").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("pairingCode", "WRONGCODEX")))).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("TOO_MANY_ATTEMPTS"));
    mvc.perform(MockMvcRequestBuilders.post("/api/v1/devices/pair").header("CF-Connecting-IP", "198.51.100.78").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("pairingCode", "WRONGCODEX")))).andExpect(status().isUnprocessableEntity());
  }
  @Test void dayCloseWarnsAboutWhatOfflineCountersHaveNotSentOrNotExplained() throws Exception {
    var a = register(); var t = terminal(a, "C"); var m = menu(a); send(t, m, 1, 1, "APPLIED"); send(t, m, 4, 4, "CONFLICT_FLAGGED");
    jdbc.update("update devices set pending_count=3 where id=?", t.id());
    get(a, "/api/v1/day-closing/current?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.readiness.openNumberGaps").value(1)).andExpect(jsonPath("$.readiness.unsyncedOrders").value(3));
  }
}
