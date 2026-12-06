package app.galla;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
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
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** Item mapping: what the platform sells becomes what the kitchen cooks (plan 27.A.4, Phase 6 slice 3a). */
@TestPropertySource(properties = "galla.integration.key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=")
class MappingApiTest extends TenantApiBase {
  @Autowired OrderInboxService inbox;
  private static final String URL = "/api/v1/integrations/mappings";

  private UUID account(Acct a) throws Exception {
    var in = new HashMap<String, Object>(Map.of("outletId", a.outlet(), "provider", "provx", "displayName", "Test platform", "externalStoreId", "s-" + UUID.randomUUID(), "credentials", "secret"));
    return id(post(a, "/api/v1/integrations/accounts", in).andExpect(status().isCreated()));
  }
  private UUID menuItem(Acct a, String name) throws Exception {
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Cat " + name)).andExpect(status().isCreated()));
    return id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", name, "basePrice", "100")).andExpect(status().isCreated()));
  }
  private InboundOrder order(String ext, String... itemIds) {
    var lines = new java.util.ArrayList<InboundOrder.Line>();
    for (var i : itemIds) lines.add(new InboundOrder.Line(i, null, "Dish " + i, BigDecimal.ONE, BigDecimal.TEN));
    return new InboundOrder(ext, Instant.now(), lines, "PREPAID", BigDecimal.TEN, null, "{}");
  }
  private ResultActions put(Acct a, Object body) throws Exception {
    return mvc.perform(MockMvcRequestBuilders.put(URL).header("Authorization", "Bearer " + a.token()).contentType(MediaType.APPLICATION_JSON).content(json(body)));
  }
  private ResultActions delete(Acct a, UUID id) throws Exception {
    return mvc.perform(MockMvcRequestBuilders.delete(URL + "/" + id).header("Authorization", "Bearer " + a.token()));
  }
  private Map<String, Object> mapped(UUID acc, String ext, UUID item) {
    var m = new HashMap<String, Object>(); m.put("accountId", acc); m.put("externalItemId", ext); m.put("externalName", "Dish " + ext); m.put("status", "MAPPED"); m.put("menuItemId", item); return m;
  }
  private String statusOf(UUID id) { return jdbc.queryForObject("select status from external_orders where id=?", String.class, id); }

  @Test void neededListsUnmappedItemsOfWaitingOrdersAndMappingMovesThoseOrders() throws Exception {
    var a = register(); var acc = account(a); var paneer = menuItem(a, "Paneer");
    var o1 = inbox.receive(acc, order("O-1", "p1", "p2")).id(); var o2 = inbox.receive(acc, order("O-2", "p1")).id();
    var needed = body(get(a, URL + "/needed?accountId=" + acc).andExpect(status().isOk()).andReturn());
    assertEquals(2, needed.size());
    assertEquals("p1", needed.get(0).get("externalItemId").asText(), "the item on most orders comes first");
    assertEquals(2, needed.get(0).get("orders").asInt());
    assertEquals("O-1", needed.get(0).get("firstExternalOrderId").asText());

    put(a, mapped(acc, "p1", paneer)).andExpect(status().isOk()).andExpect(jsonPath("$.menuItemName").value("Paneer"));
    assertEquals("NEEDS_MAPPING", statusOf(o1), "p2 is still unmapped");
    assertEquals("MAPPED", statusOf(o2));
    var ignore = new HashMap<String, Object>(); ignore.put("accountId", acc); ignore.put("externalItemId", "p2"); ignore.put("status", "IGNORED");
    put(a, ignore).andExpect(status().isOk());
    assertEquals("MAPPED", statusOf(o1));
    assertEquals(0, body(get(a, URL + "/needed?accountId=" + acc).andReturn()).size());
    assertEquals(2, body(get(a, URL + "?accountId=" + acc).andReturn()).size());
  }

  @Test void savingAgainChangesTheMappingInsteadOfDuplicatingIt() throws Exception {
    var a = register(); var acc = account(a); var one = menuItem(a, "One"); var two = menuItem(a, "Two");
    var first = id(put(a, mapped(acc, "p1", one)).andExpect(status().isOk()));
    var second = id(put(a, mapped(acc, "p1", two)).andExpect(status().isOk()));
    assertEquals(first, second);
    assertEquals(1, jdbc.queryForObject("select count(*) from external_item_mappings where integration_account_id=?", Integer.class, acc));
    assertEquals(two, jdbc.queryForObject("select menu_item_id from external_item_mappings where id=?", UUID.class, first));
  }

  @Test void removingAMappingSendsAMappedOrderBackToNeedsMapping() throws Exception {
    var a = register(); var acc = account(a); var item = menuItem(a, "Item");
    var mapId = id(put(a, mapped(acc, "p1", item)).andExpect(status().isOk()));
    var o = inbox.receive(acc, order("O-1", "p1")).id();
    assertEquals("MAPPED", statusOf(o));
    delete(a, mapId).andExpect(status().isNoContent());
    assertEquals("NEEDS_MAPPING", statusOf(o));
    delete(a, mapId).andExpect(status().isNotFound());
  }

  @Test void badMappingsAreRefused() throws Exception {
    var a = register(); var acc = account(a); var item = menuItem(a, "Item");
    var none = mapped(acc, "p1", item); none.remove("menuItemId");
    put(a, none).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("MENU_ITEM_REQUIRED"));
    var ignoredWithItem = mapped(acc, "p1", item); ignoredWithItem.put("status", "IGNORED");
    put(a, ignoredWithItem).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("IGNORED_HAS_NO_ITEM"));
    put(a, mapped(acc, "p1", UUID.randomUUID())).andExpect(status().isNotFound());
    var stranger = mapped(acc, "p1", item); stranger.put("itemVariantId", UUID.randomUUID());
    put(a, stranger).andExpect(status().isNotFound());
    var badStatus = mapped(acc, "p1", item); badStatus.put("status", "MAYBE");
    put(a, badStatus).andExpect(status().isUnprocessableEntity());
    put(a, mapped(UUID.randomUUID(), "p1", item)).andExpect(status().isNotFound());
  }

  @Test void anotherRestaurantsItemOrAccountIsInvisible() throws Exception {
    var a = register(); var acc = account(a);
    var b = register(); var theirItem = menuItem(b, "Theirs");
    put(a, mapped(acc, "p1", theirItem)).andExpect(status().isNotFound());
    get(b, URL + "?accountId=" + acc).andExpect(status().isNotFound());
    get(b, URL + "/needed?accountId=" + acc).andExpect(status().isNotFound());
  }

  @Test void onlyOwnerAndManagerManageMappings() throws Exception {
    var a = register(); var acc = account(a); var item = menuItem(a, "Item");
    var manager = staff(a, "MANAGER"); var cashier = staff(a, "CASHIER");
    put(manager, mapped(acc, "p1", item)).andExpect(status().isOk());
    put(cashier, mapped(acc, "p2", item)).andExpect(status().isForbidden());
    get(cashier, URL + "?accountId=" + acc).andExpect(status().isForbidden());
    get(manager, URL + "/needed?accountId=" + acc).andExpect(status().isOk());
    var anyId = id(put(a, mapped(acc, "p3", item)).andExpect(status().isOk()));
    delete(cashier, anyId).andExpect(status().isForbidden());
  }

  @Test void savingAndRemovingAreAudited() throws Exception {
    var a = register(); var acc = account(a); var item = menuItem(a, "Item");
    var mapId = id(put(a, mapped(acc, "p1", item)).andExpect(status().isOk()));
    delete(a, mapId).andExpect(status().isNoContent());
    var actions = jdbc.queryForList("select action from audit_logs where tenant_id=? and action like 'ITEM_MAPPING_%'", String.class, a.tenant());
    assertTrue(actions.containsAll(List.of("ITEM_MAPPING_SAVED", "ITEM_MAPPING_REMOVED")), actions.toString());
  }
}
