package app.galla;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** I3: buying. Paneer is bought by the kg (1000 g). */
class PurchasingApiTest extends TenantApiBase {
  record Fx(Acct a, UUID vendor, UUID paneer) {}
  static final String P = "/api/v1/purchasing";

  ResultActions put(Acct a, String url, Object body) throws Exception {
    return mvc.perform(MockMvcRequestBuilders.put(url).header("Authorization", "Bearer " + a.token()).contentType("application/json").content(json(body)));
  }
  Fx fixture() throws Exception {
    var a = register();
    var v = id(post(a, "/api/v1/inventory/vendors", Map.of("name", "Fresh Dairy")).andExpect(status().isCreated()));
    var p = id(post(a, "/api/v1/inventory/items", Map.of("name", "Paneer", "baseUnit", "g", "purchaseUnit", "kg")).andExpect(status().isCreated()));
    return new Fx(a, v, p);
  }
  ResultActions delete(Acct a, String url) throws Exception { return mvc.perform(MockMvcRequestBuilders.delete(url).header("Authorization", "Bearer " + a.token())); }
  Map<String, Object> line(UUID item, String qty, String price) { return Map.of("stockItemId", item, "quantity", qty, "unitPrice", price); }
  UUID po(Fx f, String qty, String price) throws Exception {
    return id(post(f.a(), P + "/orders", Map.of("outletId", f.a().outlet(), "vendorId", f.vendor(), "lines", List.of(line(f.paneer(), qty, price)))).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("DRAFT")));
  }
  Map<String, Object> grn(Fx f, UUID po, String invoice, String qty, String price) {
    var m = new java.util.HashMap<String, Object>(Map.of("outletId", f.a().outlet(), "vendorId", f.vendor(), "invoiceDate", "2026-12-01", "lines", List.of(line(f.paneer(), qty, price))));
    if (po != null) m.put("poId", po);
    if (invoice != null) m.put("invoiceNumber", invoice);
    return m;
  }
  UUID postedGrn(Fx f, UUID po, String invoice, String qty, String price) throws Exception {
    var g = id(post(f.a(), P + "/receipts", grn(f, po, invoice, qty, price)).andExpect(status().isCreated()));
    post(f.a(), P + "/receipts/" + g + "/post", Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));
    return g;
  }
  BigDecimal onHand(Fx f) { return jdbc.queryForObject("select coalesce(sum(on_hand),0) from stock_levels where outlet_id=? and stock_item_id=?", BigDecimal.class, f.a().outlet(), f.paneer()); }
  BigDecimal avg(Fx f) { return jdbc.queryForObject("select avg_cost from stock_levels where outlet_id=? and stock_item_id=?", BigDecimal.class, f.a().outlet(), f.paneer()); }

  @Test void aPurchaseOrderGoesDraftSentAndCanBeChangedOnlyWhileDraft() throws Exception {
    var f = fixture(); var a = f.a(); var po = po(f, "5", "84");
    get(a, P + "/orders/" + po).andExpect(status().isOk()).andExpect(jsonPath("$.number").value("PO-000001")).andExpect(jsonPath("$.totalEstimate").value(420.0)).andExpect(jsonPath("$.lines[0].purchaseUnit").value("kg"));
    put(a, P + "/orders/" + po, Map.of("outletId", a.outlet(), "vendorId", f.vendor(), "lines", List.of(line(f.paneer(), "6", "80")))).andExpect(status().isOk()).andExpect(jsonPath("$.totalEstimate").value(480.0));
    post(a, P + "/orders/" + po + "/send", Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SENT"));
    put(a, P + "/orders/" + po, Map.of("outletId", a.outlet(), "vendorId", f.vendor(), "lines", List.of(line(f.paneer(), "1", "1")))).andExpect(status().isConflict());
    post(a, P + "/orders/" + po + "/send", Map.of()).andExpect(status().isConflict());
    post(a, P + "/orders/" + po + "/cancel", Map.of()).andExpect(status().isUnprocessableEntity());
    post(a, P + "/orders/" + po + "/cancel", Map.of("reason", "Vendor out of stock")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
    get(a, P + "/orders?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("CANCELLED"));
    var two = po(f, "1", "10"); assertNotEquals(po, two);
    get(a, P + "/orders/" + two).andExpect(jsonPath("$.number").value("PO-000002"));
  }

  @Test void receivingAgainstAnOrderAddsStockAtActualCostAndTracksTheOrder() throws Exception {
    var f = fixture(); var a = f.a(); var po = po(f, "5", "84");
    post(a, P + "/receipts", grn(f, po, "INV-1", "2", "84")).andExpect(status().isConflict());            // order not sent yet
    post(a, P + "/orders/" + po + "/send", Map.of()).andExpect(status().isOk());
    postedGrn(f, po, "INV-1", "2", "84");
    assertEquals(0, new BigDecimal("2000").compareTo(onHand(f)));
    assertEquals(0, new BigDecimal("0.084").compareTo(avg(f)));
    get(a, P + "/orders/" + po).andExpect(jsonPath("$.status").value("PARTIALLY_RECEIVED")).andExpect(jsonPath("$.lines[0].receivedQty").value(2.0));
    var g2 = id(post(a, P + "/receipts", grn(f, po, "INV-2", "3", "100")).andExpect(status().isCreated()));
    post(a, P + "/receipts/" + g2 + "/post", Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.lines[0].priceAlert").value(true)).andExpect(jsonPath("$.lines[0].priceChangePercent").value(19.05));
    get(a, P + "/orders/" + po).andExpect(jsonPath("$.status").value("RECEIVED"));
    assertEquals(0, new BigDecimal("5000").compareTo(onHand(f)));
    post(a, P + "/receipts", grn(f, po, "INV-3", "1", "84")).andExpect(status().isConflict());            // order fully received
  }

  @Test void aReceiptNeedsAnInvoiceAndTheSameInvoiceCannotBeEnteredTwice() throws Exception {
    var f = fixture(); var a = f.a();
    var g = id(post(a, P + "/receipts", grn(f, null, null, "1", "84")).andExpect(status().isCreated()));
    post(a, P + "/receipts/" + g + "/post", Map.of()).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("INVOICE_REQUIRED"));
    assertEquals(0, onHand(f).signum());
    postedGrn(f, null, "AB 12", "1", "84");
    post(a, P + "/receipts", grn(f, null, "ab12", "1", "84")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DUPLICATE_VENDOR_INVOICE"));
    put(a, P + "/receipts/" + g, grn(f, null, "AB 12", "1", "84")).andExpect(status().isConflict());
  }

  @Test void aDraftReceiptCanBeEditedAndDeletedButNotAPostedOne() throws Exception {
    var f = fixture(); var a = f.a();
    var g = id(post(a, P + "/receipts", grn(f, null, "D-1", "1", "84")).andExpect(status().isCreated()));
    var body = new java.util.HashMap<>(grn(f, null, "D-1", "2", "90")); body.put("taxTotal", "9.00"); body.put("roundOff", "-0.50");
    put(a, P + "/receipts/" + g, body).andExpect(status().isOk()).andExpect(jsonPath("$.subtotal").value(180.0)).andExpect(jsonPath("$.total").value(188.5));
    delete(a, P + "/receipts/" + g).andExpect(status().isNoContent());
    var g2 = postedGrn(f, null, "D-2", "1", "84");
    put(a, P + "/receipts/" + g2, grn(f, null, "D-2", "2", "84")).andExpect(status().isConflict());
    delete(a, P + "/receipts/" + g2).andExpect(status().isConflict());
  }

  @Test void voidingAReceiptRemovesTheStockAndReopensTheOrder() throws Exception {
    var f = fixture(); var a = f.a(); var po = po(f, "5", "84");
    post(a, P + "/orders/" + po + "/send", Map.of()).andExpect(status().isOk());
    var g = postedGrn(f, po, "V-1", "5", "84");
    assertEquals(0, new BigDecimal("5000").compareTo(onHand(f)));
    post(a, P + "/receipts/" + g + "/void", Map.of()).andExpect(status().isUnprocessableEntity());
    post(a, P + "/receipts/" + g + "/void", Map.of("reason", "Wrong delivery")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("VOID"));
    assertEquals(0, onHand(f).signum());
    get(a, P + "/orders/" + po).andExpect(jsonPath("$.status").value("SENT"));
    post(a, P + "/receipts/" + g + "/void", Map.of("reason", "again")).andExpect(status().isConflict());
    postedGrn(f, null, "V-1", "1", "84");                                                                   // a voided invoice number can be reused
  }

  @Test void voidIsRefusedWhenTheStockWasAlreadyUsedAndNegativeStockIsOff() throws Exception {
    var f = fixture(); var a = f.a();
    var g = postedGrn(f, null, "U-1", "1", "84");
    put(a, "/api/v1/outlets/" + a.outlet() + "/inventory-settings", Map.of("negativeStockPolicy", "BLOCK_MANUAL", "wastageApprovalThreshold", "1000")).andExpect(status().isOk());
    post(a, "/api/v1/inventory/wastage", Map.of("outletId", a.outlet(), "stockItemId", f.paneer(), "quantity", "600", "unit", "g", "reasonCode", "SPOILAGE")).andExpect(status().isCreated());
    post(a, P + "/receipts/" + g + "/void", Map.of("reason", "Mistake")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("GRN_VOID_STOCK_USED"));
  }

  @Test void paymentsAreSetAgainstInvoicesAndShowOnThePayablesWithAging() throws Exception {
    var f = fixture(); var a = f.a();
    var body = new java.util.HashMap<>(grn(f, null, "P-1", "2", "84")); body.put("dueDate", "2020-01-31");
    var g = id(post(a, P + "/receipts", body).andExpect(status().isCreated()));
    post(a, P + "/receipts/" + g + "/post", Map.of()).andExpect(status().isOk());
    get(a, P + "/payables?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.totalDue").value(168.0)).andExpect(jsonPath("$.vendors[0].days61plus").value(168.0)).andExpect(jsonPath("$.invoices[0].balance").value(168.0));
    post(a, P + "/payments", Map.of("vendorId", f.vendor(), "outletId", a.outlet(), "amount", "100", "method", "UPI", "reference", "UTR1", "allocations", List.of(Map.of("grnId", g, "amount", "100")))).andExpect(status().isCreated()).andExpect(jsonPath("$.allocated").value(100.0));
    get(a, P + "/payables?outletId=" + a.outlet()).andExpect(jsonPath("$.totalDue").value(68.0));
    post(a, P + "/payments", Map.of("vendorId", f.vendor(), "outletId", a.outlet(), "amount", "100", "method", "CASH", "allocations", List.of(Map.of("grnId", g, "amount", "100")))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALLOCATION_EXCEEDS_INVOICE"));
    post(a, P + "/payments", Map.of("vendorId", f.vendor(), "outletId", a.outlet(), "amount", "10", "method", "CASH", "allocations", List.of(Map.of("grnId", g, "amount", "20")))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("ALLOCATION_EXCEEDS_PAYMENT"));
    post(a, P + "/payments", Map.of("vendorId", f.vendor(), "outletId", a.outlet(), "amount", "10", "method", "BARTER")).andExpect(status().isUnprocessableEntity());
    post(a, P + "/receipts/" + g + "/void", Map.of("reason", "Mistake")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("GRN_HAS_PAYMENTS"));
    var pay = id(post(a, P + "/payments", Map.of("vendorId", f.vendor(), "outletId", a.outlet(), "amount", "68", "method", "CASH", "allocations", List.of(Map.of("grnId", g, "amount", "68")))).andExpect(status().isCreated()));
    get(a, P + "/payables?outletId=" + a.outlet()).andExpect(jsonPath("$.totalDue").value(0.0)).andExpect(jsonPath("$.invoices").isEmpty());
    post(a, P + "/payments/" + pay + "/void", Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.voidedAt").isNotEmpty());
    post(a, P + "/payments/" + pay + "/void", Map.of()).andExpect(status().isConflict());
    get(a, P + "/payables?outletId=" + a.outlet()).andExpect(jsonPath("$.totalDue").value(68.0));
    get(a, P + "/payments?vendorId=" + f.vendor()).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
  }

  @Test void aReturnTakesStockOffAtTheAverageCostAndCreditsTheVendor() throws Exception {
    var f = fixture(); var a = f.a();
    postedGrn(f, null, "R-1", "3", "84");
    post(a, P + "/returns", Map.of("outletId", a.outlet(), "vendorId", f.vendor(), "reason", "Spoiled on arrival", "lines", List.of(Map.of("stockItemId", f.paneer(), "quantity", "1"))))
        .andExpect(status().isCreated()).andExpect(jsonPath("$.creditAmount").value(84.0)).andExpect(jsonPath("$.number").value("RET-000001"));
    assertEquals(0, new BigDecimal("2000").compareTo(onHand(f)));
    get(a, P + "/payables?outletId=" + a.outlet()).andExpect(jsonPath("$.totalDue").value(168.0)).andExpect(jsonPath("$.vendors[0].credits").value(84.0));
    get(a, P + "/returns?outletId=" + a.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
  }

  @Test void badInputIsRefusedClearly() throws Exception {
    var f = fixture(); var a = f.a();
    post(a, P + "/orders", Map.of("outletId", a.outlet(), "vendorId", f.vendor(), "lines", List.of())).andExpect(status().isUnprocessableEntity());
    post(a, P + "/orders", Map.of("outletId", a.outlet(), "vendorId", f.vendor(), "lines", List.of(line(f.paneer(), "1", "5"), line(f.paneer(), "2", "5")))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("DUPLICATE_ITEM"));
    post(a, P + "/orders", Map.of("outletId", a.outlet(), "vendorId", f.vendor(), "lines", List.of(line(f.paneer(), "0", "5")))).andExpect(status().isUnprocessableEntity());
    post(a, P + "/orders", Map.of("outletId", a.outlet(), "vendorId", UUID.randomUUID(), "lines", List.of(line(f.paneer(), "1", "5")))).andExpect(status().isNotFound());
  }

  @Test void anotherRestaurantCannotSeeOrTouchYourBuying() throws Exception {
    var f = fixture(); var a = f.a(); var other = register();
    var po = po(f, "1", "10"); var g = postedGrn(f, null, "X-1", "1", "84");
    get(other, P + "/orders/" + po).andExpect(status().isNotFound());
    get(other, P + "/receipts/" + g).andExpect(status().isNotFound());
    post(other, P + "/receipts/" + g + "/void", Map.of("reason", "x")).andExpect(status().isNotFound());
    get(other, P + "/orders?outletId=" + a.outlet()).andExpect(status().isNotFound());
    post(other, P + "/orders", Map.of("outletId", other.outlet(), "vendorId", f.vendor(), "lines", List.of(line(f.paneer(), "1", "5")))).andExpect(status().isNotFound());
    get(other, P + "/payables?outletId=" + other.outlet()).andExpect(status().isOk()).andExpect(jsonPath("$.totalDue").value(0.0));
  }

  @Test void cashiersCannotBuyOrPay() throws Exception {
    var f = fixture(); var cashier = staff(f.a(), "CASHIER");
    get(cashier, P + "/orders?outletId=" + f.a().outlet()).andExpect(status().isForbidden());
    post(cashier, P + "/payments", Map.of("vendorId", f.vendor(), "outletId", f.a().outlet(), "amount", "10", "method", "CASH")).andExpect(status().isForbidden());
  }
}
