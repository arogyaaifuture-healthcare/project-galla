package app.galla;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import app.galla.integration.ExternalStatus;
import app.galla.integration.InboundOrder;
import app.galla.integration.OrderInboxService;
import app.galla.integration.OrderInboxService.EventResult;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/** Online-order inbox: idempotent intake, mapping decision, expiry, provider cancels and staff rejection (plan 27.A, Phase 6 slice 2). */
@TestPropertySource(properties = "galla.integration.key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=")
class OrderInboxApiTest extends TenantApiBase {
  @Autowired OrderInboxService inbox;

  private UUID account(Acct a) throws Exception {
    var in = new HashMap<String, Object>(Map.of("outletId", a.outlet(), "provider", "provx", "displayName", "Test platform", "externalStoreId", "s-" + UUID.randomUUID(), "credentials", "secret"));
    return id(post(a, "/api/v1/integrations/accounts", in).andExpect(status().isCreated()));
  }
  private InboundOrder order(String ext, String... itemIds) {
    var lines = new java.util.ArrayList<InboundOrder.Line>();
    for (var i : itemIds) lines.add(new InboundOrder.Line(i, null, "Dish " + i, new BigDecimal("2"), new BigDecimal("120.5")));
    return new InboundOrder(ext, Instant.now(), lines, "PREPAID", new BigDecimal("241.00"), "no onion", "{\"x\":1}");
  }
  private UUID menuItem(Acct a) throws Exception {
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Mains")).andExpect(status().isCreated()));
    return id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Paneer", "basePrice", "100")).andExpect(status().isCreated()));
  }
  private void map(Acct a, UUID acc, String ext, String variant, String status, UUID menuItem) {
    jdbc.update("insert into external_item_mappings (tenant_id, integration_account_id, external_item_id, external_variant_id, status, menu_item_id) values (?,?,?,?,?,?)", a.tenant(), acc, ext, variant, status, menuItem);
  }
  private String statusOf(UUID id) { return jdbc.queryForObject("select status from external_orders where id=?", String.class, id); }

  @Test void aNewOrderIsStoredOnceEvenIfTheSameOrderArrivesAgain() throws Exception {
    var a = register(); var acc = account(a);
    var first = inbox.receive(acc, order("ORD-1", "p1"));
    assertTrue(first.created()); assertEquals("NEEDS_MAPPING", first.status());
    var again = inbox.receive(acc, order("ORD-1", "p1"));
    assertFalse(again.created()); assertEquals(first.id(), again.id());
    assertEquals(1, jdbc.queryForObject("select count(*) from external_orders where integration_account_id=?", Integer.class, acc));
    assertEquals(2, jdbc.queryForObject("select count(*) from external_status_events where external_order_id=?", Integer.class, first.id()), "received, then needs mapping; the replay adds nothing");
    assertEquals(180, jdbc.queryForObject("select extract(epoch from accept_by - received_at)::int from external_orders where id=?", Integer.class, first.id()));
  }

  @Test void mappingDecidesWhetherAnOrderWaitsForMappingOrForAPerson() throws Exception {
    var a = register(); var acc = account(a); var item = menuItem(a);
    map(a, acc, "p1", "", "MAPPED", item); map(a, acc, "fee", "", "IGNORED", null);
    assertEquals("MAPPED", inbox.receive(acc, order("O-A", "p1", "fee")).status());
    assertEquals("NEEDS_MAPPING", inbox.receive(acc, order("O-B", "p1", "other")).status());
    assertEquals("NEEDS_MAPPING", inbox.receive(acc, order("O-C", "fee")).status(), "only ignored lines");
    var variant = new InboundOrder("O-D", Instant.now(), List.of(new InboundOrder.Line("p1", "large", "Paneer large", BigDecimal.ONE, BigDecimal.TEN)), "COD", null, null, "{}");
    assertEquals("NEEDS_MAPPING", inbox.receive(acc, variant).status(), "an unmapped variant never falls back to the base item");
  }

  @Test void badOrdersAndDisabledAccountsAreRefused() throws Exception {
    var a = register(); var acc = account(a);
    assertEquals(422, assertThrows(app.galla.common.ApiException.class, () -> inbox.receive(acc, order(" ", "p1"))).status().value());
    var noQty = new InboundOrder("O-Q", Instant.now(), List.of(new InboundOrder.Line("p1", null, "x", BigDecimal.ZERO, BigDecimal.ONE)), null, null, null, "{}");
    assertEquals(422, assertThrows(app.galla.common.ApiException.class, () -> inbox.receive(acc, noQty)).status().value());
    assertEquals(404, assertThrows(app.galla.common.ApiException.class, () -> inbox.receive(UUID.randomUUID(), order("O-1", "p1"))).status().value());
    patch(a, "/api/v1/integrations/accounts/" + acc, Map.of("enabled", false)).andExpect(status().isOk());
    assertEquals("INTEGRATION_DISABLED", assertThrows(app.galla.common.ApiException.class, () -> inbox.receive(acc, order("O-2", "p1"))).code());
  }

  @Test void staffSeeTheInboxWithLiveMappingStateAndCanRejectWithAReason() throws Exception {
    var a = register(); var acc = account(a); var item = menuItem(a); var cashier = staff(a, "CASHIER"); var kitchen = staff(a, "KITCHEN"); var waiter = staff(a, "CAPTAIN");
    var id = inbox.receive(acc, order("O-1", "p1")).id();
    get(cashier, "/api/v1/integrations/orders?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].status").value("NEEDS_MAPPING"))
        .andExpect(jsonPath("$[0].lines[0].mapping").value("UNMAPPED")).andExpect(jsonPath("$[0].lines[0].quantity").value("2")).andExpect(jsonPath("$[0].lines[0].unitPrice").value("120.50"))
        .andExpect(jsonPath("$[0].providerOrderTotal").value("241.00")).andExpect(jsonPath("$[0].note").value("no onion")).andExpect(jsonPath("$[0].accountName").value("Test platform"));
    map(a, acc, "p1", "", "MAPPED", item);
    get(kitchen, "/api/v1/integrations/orders/" + id).andExpect(status().isOk()).andExpect(jsonPath("$.order.lines[0].mapping").value("MAPPED")).andExpect(jsonPath("$.events.length()").value(2));
    get(waiter, "/api/v1/integrations/orders").andExpect(status().isForbidden());
    get(a, "/api/v1/integrations/orders?status=BOGUS").andExpect(status().isUnprocessableEntity());
    get(a, "/api/v1/integrations/orders?status=EXPIRED").andExpect(jsonPath("$.length()").value(0));

    post(kitchen, "/api/v1/integrations/orders/" + id + "/reject", Map.of("reason", "busy")).andExpect(status().isForbidden());
    post(cashier, "/api/v1/integrations/orders/" + id + "/reject", Map.of("reason", " ")).andExpect(status().isUnprocessableEntity());
    post(cashier, "/api/v1/integrations/orders/" + id + "/reject", Map.of("reason", " Too busy ")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED")).andExpect(jsonPath("$.rejectReason").value("Too busy"));
    post(cashier, "/api/v1/integrations/orders/" + id + "/reject", Map.of("reason", "again")).andExpect(status().isOk()).andExpect(jsonPath("$.rejectReason").value("Too busy"));
    assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='ONLINE_ORDER_REJECTED'", Integer.class, a.tenant()));
    var other = register();
    get(other, "/api/v1/integrations/orders/" + id).andExpect(status().isNotFound());
    post(other, "/api/v1/integrations/orders/" + id + "/reject", Map.of("reason", "x")).andExpect(status().isNotFound());
    get(other, "/api/v1/integrations/orders?outletId=" + a.outlet()).andExpect(status().isNotFound());
  }

  @Test void ordersNobodyAnswersInTimeExpireAndCannotBeRejectedAfterwards() throws Exception {
    var a = register(); var acc = account(a);
    var id = inbox.receive(acc, order("O-1", "p1")).id();
    jdbc.update("update external_orders set received_at = now() - interval '10 minutes', accept_by = now() - interval '5 minutes' where id=?", id);
    get(a, "/api/v1/integrations/orders").andExpect(jsonPath("$[0].status").value("EXPIRED"));
    assertEquals("EXPIRED", statusOf(id));
    post(a, "/api/v1/integrations/orders/" + id + "/reject", Map.of("reason", "late")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ILLEGAL_TRANSITION"));
    get(a, "/api/v1/integrations/orders/" + id).andExpect(jsonPath("$.events.length()").value(3));
  }

  @Test void aPlatformCancelIsAppliedOnceAndRepliesAreHarmless() throws Exception {
    var a = register(); var acc = account(a);
    var id = inbox.receive(acc, order("O-1", "p1")).id();
    assertEquals(EventResult.UNKNOWN_ORDER, inbox.applyProviderStatus(acc, "nope", ExternalStatus.CANCELLED, "e1", null));
    assertEquals(EventResult.APPLIED, inbox.applyProviderStatus(acc, "O-1", ExternalStatus.CANCELLED, "e1", "Customer cancelled"));
    assertEquals("CANCELLED", statusOf(id));
    assertEquals("Customer cancelled", jdbc.queryForObject("select cancel_reason from external_orders where id=?", String.class, id));
    assertEquals(EventResult.DUPLICATE_EVENT, inbox.applyProviderStatus(acc, "O-1", ExternalStatus.CANCELLED, "e1", "Customer cancelled"));
    assertEquals(EventResult.NO_CHANGE, inbox.applyProviderStatus(acc, "O-1", ExternalStatus.CANCELLED, "e2", null));
    assertEquals(EventResult.ILLEGAL_TRANSITION, inbox.applyProviderStatus(acc, "O-1", ExternalStatus.MAPPED, "e3", null));
    assertEquals("CANCELLED", statusOf(id));
    assertThrows(Exception.class, () -> jdbc.update("update external_status_events set status='X' where external_order_id=?", id), "history cannot be edited");
  }
}
