package app.galla;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import app.galla.integration.ExternalStatus;
import app.galla.integration.InboundOrder;
import app.galla.integration.OrderInboxService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/** Accepting an online order: it becomes a delivery order in the kitchen, by hand or automatically (plan 27.A, Phase 6 slice 3b). */
@TestPropertySource(properties = "galla.integration.key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=")
class OnlineOrderAcceptApiTest extends TenantApiBase {
  @Autowired OrderInboxService inbox;
  private static final String URL = "/api/v1/integrations/orders/";

  private UUID account(Acct a) throws Exception {
    var in = new HashMap<String, Object>(Map.of("outletId", a.outlet(), "provider", "provx", "displayName", "Test platform", "externalStoreId", "s-" + UUID.randomUUID(), "credentials", "secret"));
    return id(post(a, "/api/v1/integrations/accounts", in).andExpect(status().isCreated()));
  }
  private UUID naan(Acct a) throws Exception {
    var station = id(post(a, "/api/v1/stations", Map.of("outletId", a.outlet(), "name", "Tandoor")).andExpect(status().isCreated()));
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Breads")).andExpect(status().isCreated()));
    var item = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Butter Naan", "basePrice", "40.00")).andExpect(status().isCreated()));
    jdbc.update("update menu_items set station_id=? where id=?", station, item);
    return item;
  }
  private void map(Acct a, UUID acc, String ext, UUID item) {
    jdbc.update("insert into external_item_mappings (tenant_id, integration_account_id, external_item_id, external_variant_id, status, menu_item_id) values (?,?,?,?,?,?)", a.tenant(), acc, ext, "", "MAPPED", item);
  }
  private InboundOrder order(String ext, String qty, String... itemIds) {
    var lines = new java.util.ArrayList<InboundOrder.Line>();
    for (var i : itemIds) lines.add(new InboundOrder.Line(i, null, "Dish " + i, new BigDecimal(qty), new BigDecimal("999.00")));
    return new InboundOrder(ext, Instant.now(), lines, "PREPAID", new BigDecimal("999.00"), "no onion", "{}");
  }
  private String statusOf(UUID id) { return jdbc.queryForObject("select status from external_orders where id=?", String.class, id); }
  private int events(UUID id, String status) { return jdbc.queryForObject("select count(*) from external_status_events where external_order_id=? and status=?", Integer.class, id, status); }
  private int partnerOrders(Acct a) { return jdbc.queryForObject("select count(*) from orders where tenant_id=? and order_source='PARTNER'", Integer.class, a.tenant()); }

  @Test void acceptingPutsAPricedDeliveryOrderInTheKitchen() throws Exception {
    var a = register(); var acc = account(a); var naan = naan(a); map(a, acc, "p1", naan);
    var cashier = staff(a, "CASHIER"); var kitchen = staff(a, "KITCHEN");
    var id = inbox.receive(acc, order("ORD-1", "2", "p1")).id();
    post(kitchen, URL + id + "/accept", Map.of()).andExpect(status().isForbidden());
    var orderId = UUID.fromString(body(post(cashier, URL + id + "/accept", Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACCEPTED")).andExpect(jsonPath("$.autoAccepted").value(false)).andReturn()).get("orderId").asText());
    get(a, "/api/v1/orders/" + orderId).andExpect(jsonPath("$.order.orderType").value("DELIVERY")).andExpect(jsonPath("$.order.subtotal").value("80.00"))
        .andExpect(jsonPath("$.kots", hasSize(1))).andExpect(jsonPath("$.items[0].unitPrice").value("40.00")).andExpect(jsonPath("$.notes", containsString("no onion")));
    var row = jdbc.queryForMap("select order_source, partner_name, external_ref, opened_by from orders where id=?", orderId);
    assertEquals("PARTNER", row.get("order_source")); assertEquals("Test platform", row.get("partner_name")); assertEquals("ORD-1", row.get("external_ref")); assertEquals(cashier.user(), row.get("opened_by"));
    assertEquals(cashier.user(), jdbc.queryForObject("select accepted_by from external_orders where id=?", UUID.class, id));
    assertEquals(1, events(id, "ACCEPTED"));
    assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='ONLINE_ORDER_ACCEPTED'", Integer.class, a.tenant()));
    post(cashier, URL + id + "/accept", Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.orderId").value(orderId.toString()));
    assertEquals(1, partnerOrders(a), "accepting twice must not create a second order");
    post(a, URL + id + "/reject", Map.of("reason", "late")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ILLEGAL_TRANSITION"));
    post(register(), URL + id + "/accept", Map.of()).andExpect(status().isNotFound());
  }

  @Test void anOrderThatCannotBePlacedStaysInTheInboxUntouched() throws Exception {
    var a = register(); var acc = account(a); var naan = naan(a); map(a, acc, "p1", naan);
    var unmapped = inbox.receive(acc, order("O-1", "1", "p1", "zzz")).id();
    post(a, URL + unmapped + "/accept", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NEEDS_MAPPING"));
    var fraction = inbox.receive(acc, order("O-2", "0.0005", "p1")).id();
    post(a, URL + fraction + "/accept", Map.of()).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("QUANTITY_UNSUPPORTED"));
    var ok = inbox.receive(acc, order("O-3", "1", "p1")).id();
    jdbc.update("update menu_items set available=false where id=?", naan);
    post(a, URL + ok + "/accept", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ITEM_UNAVAILABLE"));
    assertEquals("MAPPED", statusOf(ok)); assertEquals(0, partnerOrders(a), "nothing half-created");
    jdbc.update("update external_orders set received_at = now() - interval '10 minutes', accept_by = now() - interval '5 minutes' where id=?", ok);
    post(a, URL + ok + "/accept", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORDER_EXPIRED"));
  }

  @Test void autoAcceptPlacesTheOrderAtOnceAndAFailureLeavesItForAPerson() throws Exception {
    var a = register(); var acc = account(a); var naan = naan(a); map(a, acc, "p1", naan);
    patch(a, "/api/v1/integrations/accounts/" + acc, Map.of("autoAccept", true)).andExpect(status().isOk());
    var done = inbox.receive(acc, order("A-1", "1", "p1"));
    assertEquals("ACCEPTED", done.status());
    var row = jdbc.queryForMap("select auto_accepted, accepted_by, order_id from external_orders where id=?", done.id());
    assertEquals(true, row.get("auto_accepted")); assertNull(row.get("accepted_by")); assertNotNull(row.get("order_id"));
    assertEquals(a.user(), jdbc.queryForObject("select opened_by from orders where id=?", UUID.class, row.get("order_id")), "recorded against the owner");

    jdbc.update("update menu_items set available=false where id=?", naan);
    var failed = inbox.receive(acc, order("A-2", "1", "p1"));
    assertEquals("MAPPED", failed.status());
    assertEquals("MAPPED", statusOf(failed.id())); assertEquals(1, events(failed.id(), "AUTO_ACCEPT_FAILED")); assertEquals(1, partnerOrders(a));
    jdbc.update("update menu_items set available=true where id=?", naan);
    post(a, URL + failed.id() + "/accept", Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACCEPTED"));
  }

  @Test void mappingAWaitingOrderOnAnAutoAcceptStoreAcceptsIt() throws Exception {
    var a = register(); var acc = account(a); var naan = naan(a);
    patch(a, "/api/v1/integrations/accounts/" + acc, Map.of("autoAccept", true)).andExpect(status().isOk());
    var r = inbox.receive(acc, order("A-1", "1", "p1"));
    assertEquals("NEEDS_MAPPING", r.status());
    map(a, acc, "p1", naan);
    inbox.reevaluate(acc);
    assertEquals("ACCEPTED", statusOf(r.id()));
  }

  @Test void aPlatformCancelAlsoCancelsTheKitchenOrderOrTellsAPerson() throws Exception {
    var a = register(); var acc = account(a); var naan = naan(a); map(a, acc, "p1", naan);
    var id = inbox.receive(acc, order("C-1", "1", "p1")).id();
    var orderId = UUID.fromString(body(post(a, URL + id + "/accept", Map.of()).andReturn()).get("orderId").asText());
    assertEquals(OrderInboxService.EventResult.APPLIED, inbox.applyProviderStatus(acc, "C-1", ExternalStatus.CANCELLED, "e1", "Customer cancelled"));
    assertEquals("CANCELLED", statusOf(id));
    assertEquals("CANCELLED", jdbc.queryForObject("select status from orders where id=?", String.class, orderId));
    assertEquals(1, events(id, "KITCHEN_ORDER_CANCELLED"));

    var id2 = inbox.receive(acc, order("C-2", "1", "p1")).id();
    var orderId2 = UUID.fromString(body(post(a, URL + id2 + "/accept", Map.of()).andReturn()).get("orderId").asText());
    jdbc.update("update orders set status='PAID' where id=?", orderId2);
    assertEquals(OrderInboxService.EventResult.APPLIED, inbox.applyProviderStatus(acc, "C-2", ExternalStatus.CANCELLED, "e2", null));
    assertEquals("CANCELLED", statusOf(id2), "the platform's truth is recorded");
    assertEquals("PAID", jdbc.queryForObject("select status from orders where id=?", String.class, orderId2), "a paid order is never cancelled by a platform message");
    assertEquals(1, events(id2, "KITCHEN_CANCEL_NEEDS_ATTENTION"));
    assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='ONLINE_ORDER_KITCHEN_CANCEL_FAILED'", Integer.class, a.tenant()));
  }
}
