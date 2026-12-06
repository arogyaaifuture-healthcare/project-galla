package app.galla;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import app.galla.integration.InboundOrder;
import app.galla.integration.OrderInboxService;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/** Settlement figures, payouts and the orders-versus-payouts report (plan 27.A.8), plus staff moving an order along (Phase 6 slice 6). */
@TestPropertySource(properties = {"galla.integration.key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=", "galla.integration.fake-platform=true"})
class ReconciliationApiTest extends TenantApiBase {
  @Autowired OrderInboxService inbox;
  private static final String BASE = "/api/v1/integrations/";
  private int seq = 100;

  private UUID account(Acct a) throws Exception {
    var in = new HashMap<String, Object>(Map.of("outletId", a.outlet(), "provider", "provx", "displayName", "Test platform", "externalStoreId", "s-" + UUID.randomUUID(), "credentials", "creds"));
    return id(post(a, BASE + "accounts", in).andExpect(status().isCreated()));
  }
  private UUID naan(Acct a) throws Exception {
    var station = id(post(a, "/api/v1/stations", Map.of("outletId", a.outlet(), "name", "Tandoor")).andExpect(status().isCreated()));
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Breads")).andExpect(status().isCreated()));
    var item = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Butter Naan", "basePrice", "40.00")).andExpect(status().isCreated()));
    jdbc.update("update menu_items set station_id=? where id=?", station, item);
    jdbc.update("insert into external_item_mappings (tenant_id, integration_account_id, external_item_id, external_variant_id, status, menu_item_id) values (?,?,?,?,?,?)", a.tenant(), accountOf(a), "p1", "", "MAPPED", item);
    return item;
  }
  private UUID lastAccount;
  private UUID accountOf(Acct a) { return lastAccount; }
  private UUID received(UUID acc, String ext) {
    return inbox.receive(acc, new InboundOrder(ext, Instant.now(), List.of(new InboundOrder.Line("p1", null, "Naan", BigDecimal.ONE, BigDecimal.TEN)), "PREPAID", new BigDecimal("500.00"), null, "{}")).id();
  }
  private UUID accepted(Acct a, UUID acc, String ext) throws Exception {
    var id = received(acc, ext); post(a, BASE + "orders/" + id + "/accept", Map.of()).andExpect(status().isOk()); return id;
  }
  private void handOver(Acct a, UUID id) throws Exception { post(a, BASE + "orders/" + id + "/status", Map.of("status", "READY")).andExpect(status().isOk()); post(a, BASE + "orders/" + id + "/status", Map.of("status", "HANDED_OVER")).andExpect(status().isOk()); }
  private LocalDate dateOf(UUID ext) { return jdbc.queryForObject("select o.business_date from orders o join external_orders e on e.order_id=o.id where e.id=?", LocalDate.class, ext); }
  private void bill(Acct a, UUID ext, String total) {
    var o = jdbc.queryForMap("select order_id, outlet_id from external_orders where id=?", ext);
    jdbc.update("insert into bills (id, tenant_id, outlet_id, order_id, fiscal_year, bill_seq, bill_number, prices_include_tax, currency_code, subtotal, tax_total, total_before_round_off, grand_total, generated_by) values (gen_random_uuid(),?,?,?,?,?,?,false,'INR',?,0,?,?,?)",
        a.tenant(), o.get("outlet_id"), o.get("order_id"), "2026-27", ++seq, "B-" + seq, new BigDecimal(total), new BigDecimal(total), new BigDecimal(total), a.user());
  }
  private Acct setup() throws Exception { var a = register(); lastAccount = account(a); naan(a); return a; }

  @Test void staffMoveAnAcceptedOrderAlongAndThePlatformIsTold() throws Exception {
    var a = setup(); var acc = lastAccount; var id = accepted(a, acc, "P-1"); var kitchen = staff(a, "KITCHEN");
    post(kitchen, BASE + "orders/" + id + "/status", Map.of("status", "HANDED_OVER")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ILLEGAL_TRANSITION"));
    post(kitchen, BASE + "orders/" + id + "/status", Map.of("status", "PREPARING")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PREPARING"));
    post(kitchen, BASE + "orders/" + id + "/status", Map.of("status", "PREPARING")).andExpect(status().isOk());
    post(kitchen, BASE + "orders/" + id + "/status", Map.of("status", "READY")).andExpect(status().isOk());
    post(kitchen, BASE + "orders/" + id + "/status", Map.of("status", "HANDED_OVER")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("HANDED_OVER"));
    post(a, BASE + "orders/" + id + "/status", Map.of("status", "ACCEPTED")).andExpect(status().isUnprocessableEntity());
    for (var type : List.of("MARK_PREPARING", "MARK_READY", "HANDOVER"))
      assertEquals(1, jdbc.queryForObject("select count(*) from integration_sync_jobs where external_order_id=? and job_type=?", Integer.class, id, type), type);
    var waiting = received(acc, "P-2");
    post(a, BASE + "orders/" + waiting + "/status", Map.of("status", "READY")).andExpect(status().isConflict());
    post(a, BASE + "orders/" + UUID.randomUUID() + "/status", Map.of("status", "READY")).andExpect(status().isNotFound());
  }

  @Test void settlementFiguresAreRecordedAsGivenByOwnerAndManagerOnly() throws Exception {
    var a = setup(); var acc = lastAccount; var id = accepted(a, acc, "P-1"); var cashier = staff(a, "CASHIER"); var manager = staff(a, "MANAGER");
    var url = BASE + "orders/" + id + "/settlement";
    patch(cashier, url, Map.of("settlementAmount", "400")).andExpect(status().isForbidden());
    patch(a, url, Map.of()).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("NOTHING_TO_SET"));
    patch(a, url, Map.of("commissionPercent", "101")).andExpect(status().isUnprocessableEntity());
    patch(a, url, Map.of("settlementAmount", "-5")).andExpect(status().isUnprocessableEntity());
    patch(manager, url, Map.of("commissionPercent", "20", "settlementAmount", "400")).andExpect(status().isOk()).andExpect(jsonPath("$.commissionPercent").value("20.00")).andExpect(jsonPath("$.settlementAmount").value("400.00")).andExpect(jsonPath("$.commissionAmount").doesNotExist());
    patch(a, url, Map.of("commissionAmount", "100")).andExpect(status().isOk()).andExpect(jsonPath("$.settlementAmount").value("400.00")).andExpect(jsonPath("$.commissionAmount").value("100.00"));
    assertEquals(2, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='PARTNER_SETTLEMENT_ENTERED'", Integer.class, a.tenant()));
    var waiting = received(acc, "P-2");
    patch(a, BASE + "orders/" + waiting + "/settlement", Map.of("settlementAmount", "1")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORDER_NOT_ACCEPTED"));
    patch(register(), url, Map.of("settlementAmount", "1")).andExpect(status().isNotFound());
  }

  @Test void payoutsAreValidatedListedAndTenantScoped() throws Exception {
    var a = setup(); var acc = lastAccount; var d = LocalDate.of(2026, 12, 1);
    var ok = new HashMap<String, Object>(Map.of("accountId", acc, "periodFrom", d.toString(), "periodTo", d.plusDays(6).toString(), "amountReceived", "1234.5", "reference", "UTR123"));
    post(a, BASE + "payouts", ok).andExpect(status().isCreated()).andExpect(jsonPath("$.amountReceived").value("1234.50")).andExpect(jsonPath("$.reference").value("UTR123"));
    var backwards = new HashMap<>(ok); backwards.put("periodTo", d.minusDays(1).toString());
    post(a, BASE + "payouts", backwards).andExpect(status().isUnprocessableEntity());
    var negative = new HashMap<>(ok); negative.put("amountReceived", "-1");
    post(a, BASE + "payouts", negative).andExpect(status().isUnprocessableEntity());
    post(staff(a, "CASHIER"), BASE + "payouts", ok).andExpect(status().isForbidden());
    get(a, BASE + "payouts?accountId=" + acc).andExpect(jsonPath("$", hasSize(1)));
    var b = register();
    get(b, BASE + "payouts?accountId=" + acc).andExpect(status().isNotFound());
    var other = new HashMap<>(ok); post(b, BASE + "payouts", other).andExpect(status().isNotFound());
    assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action='PARTNER_PAYOUT_ENTERED'", Integer.class, a.tenant()));
  }

  @Test void theReportSetsHandedOverSettlementsAgainstPayoutsAndGuessesNothing() throws Exception {
    var a = setup(); var acc = lastAccount;
    var one = accepted(a, acc, "=HYPERLINK(\"x\")"); var two = accepted(a, acc, "P-2"); var three = accepted(a, acc, "P-3");
    handOver(a, one); handOver(a, two);
    patch(a, BASE + "orders/" + one + "/settlement", Map.of("commissionPercent", "20", "settlementAmount", "400")).andExpect(status().isOk());
    bill(a, one, "480.00");
    var day = dateOf(one);
    jdbc.update("insert into orders (id, tenant_id, outlet_id, order_no, business_date, order_type, opened_by, order_source, partner_name, external_ref) values (gen_random_uuid(),?,?,9001,?,'DELIVERY',?,'PARTNER','Test platform','MANUAL-1')", a.tenant(), a.outlet(), day, a.user());
    post(a, BASE + "payouts", Map.of("accountId", acc, "periodFrom", day.toString(), "periodTo", day.toString(), "amountReceived", "350")).andExpect(status().isCreated());
    post(a, BASE + "payouts", Map.of("accountId", acc, "periodFrom", day.minusDays(10).toString(), "periodTo", day.plusDays(1).toString(), "amountReceived", "999")).andExpect(status().isCreated());

    var q = "?accountId=" + acc + "&from=" + day + "&to=" + day;
    get(a, BASE + "reconciliation" + q).andExpect(status().isOk())
        .andExpect(jsonPath("$.expected").value("400.00")).andExpect(jsonPath("$.received").value("350.00")).andExpect(jsonPath("$.difference").value("-50.00"))
        .andExpect(jsonPath("$.handedOver").value(2)).andExpect(jsonPath("$.handedOverWithoutSettlement").value(1)).andExpect(jsonPath("$.payoutCount").value(1))
        .andExpect(jsonPath("$.orders", hasSize(3))).andExpect(jsonPath("$.manualOrders", hasSize(1))).andExpect(jsonPath("$.manualOrders[0].externalRef").value("MANUAL-1"))
        .andExpect(jsonPath("$.orders[?(@.externalOrderId == 'P-3')].status").value("ACCEPTED"))
        .andExpect(jsonPath("$.orders[?(@.settlementAmount == '400.00')].gallaBillTotal").value("480.00")).andExpect(jsonPath("$.orders[?(@.settlementAmount == '400.00')].platformTotal").value("500.00"));

    var csv = get(a, BASE + "reconciliation/csv" + q).andExpect(status().isOk()).andExpect(content().contentTypeCompatibleWith("text/csv")).andExpect(header().string("Content-Disposition", containsString("attachment"))).andReturn().getResponse().getContentAsString();
    assertTrue(csv.startsWith("Type,Order id,Business date"), csv);
    assertTrue(csv.contains("'=HYPERLINK(\"\"x\"\")"), "a platform-supplied id that starts with = must not run as a formula: " + csv);
    assertTrue(csv.contains("MANUAL,MANUAL-1")); assertTrue(csv.contains("Expected (settlement of handed-over orders),400.00"));
    assertNotNull(three);
  }

  @Test void theReportRefusesBadRangesAndOtherRestaurantsAndRoles() throws Exception {
    var a = setup(); var acc = lastAccount; var day = LocalDate.of(2026, 12, 1);
    get(a, BASE + "reconciliation?accountId=" + acc + "&from=" + day + "&to=" + day.minusDays(1)).andExpect(status().isUnprocessableEntity());
    get(a, BASE + "reconciliation?accountId=" + acc + "&from=" + day + "&to=" + day.plusDays(92)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REPORT_RANGE_TOO_LARGE"));
    get(a, BASE + "reconciliation?accountId=" + acc + "&from=" + day + "&to=" + day.plusDays(91)).andExpect(status().isOk());
    get(register(), BASE + "reconciliation?accountId=" + acc + "&from=" + day + "&to=" + day).andExpect(status().isNotFound());
    get(staff(a, "CASHIER"), BASE + "reconciliation?accountId=" + acc + "&from=" + day + "&to=" + day).andExpect(status().isForbidden());
    get(staff(a, "MANAGER"), BASE + "reconciliation/csv?accountId=" + acc + "&from=" + day + "&to=" + day).andExpect(status().isOk());
  }
}
