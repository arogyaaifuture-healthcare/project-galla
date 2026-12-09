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
    var c = new LinkedHashMap<String, Object>(); c.put("commandId", commandId); c.put("deviceSeq", ++seq); c.put("type", "ORDER_SYNC"); c.put("schemaVersion", 1); c.put("aggregateId", order); c.put("clientCreatedAt", "2026-12-09T06:04:00Z"); c.put("payload", payload); return c;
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
    assertEquals(1, count("select count(*) from bill_line_taxes t join bill_lines l on l.id=t.bill_line_id where l.bill_id=? and t.tax_amount=5", bill));
    assertEquals(1, count("select count(*) from audit_logs where tenant_id=? and action='OFFLINE_ORDER_SYNCED'", a.tenant()));
    get(a, "/api/v1/orders/" + order).andExpect(status().isOk()).andExpect(jsonPath("$.order.status").value("PAID"));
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
    var bad = new LinkedHashMap<String, Object>(upi); bad.put("payments", List.of(Map.of("id", UUID.randomUUID(), "method", "UPI", "amount", "210", "createdAt", "2026-12-09T06:03:00Z")));
    push(t, cmd(UUID.randomUUID(), order, doc(order, 1, List.of(item(line, m, "2", "100", null)), List.of(), List.of(bad)))).andExpect(jsonPath("$.results[0].error").value("PAYMENT_METHOD_INVALID"));
    get(a, "/api/v1/sync/commands?outletId=" + a.outlet() + "&status=REJECTED").andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(6))).andExpect(jsonPath("$[0].payload").isNotEmpty());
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
}
