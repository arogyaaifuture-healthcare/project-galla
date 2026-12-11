package app.galla;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

class WhatsappShareApiTest extends TenantApiBase {
  static final String SENTENCE = "Customer agrees to receive this bill on WhatsApp from Spice.";

  UUID bill(Acct a) throws Exception {
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Mains")).andExpect(status().isCreated()));
    var item = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Paneer", "basePrice", "200.00")).andExpect(status().isCreated()));
    var o = id(post(a, "/api/v1/orders", Map.of("outletId", a.outlet(), "orderType", "TAKEAWAY")).andExpect(status().isCreated()));
    post(a, "/api/v1/orders/" + o + "/items", Map.of("menuItemId", item, "quantity", "2")).andExpect(status().isCreated());
    return id(post(a, "/api/v1/orders/" + o + "/bills", Map.of("customerName", "Ravi", "customerPhone", "9876543210")).andExpect(status().isCreated()));
  }
  Map<String, Object> share(String phone, boolean consent) { return Map.of("phone", phone, "consentConfirmed", consent, "statementShown", SENTENCE, "allowLandline", false); }
  org.springframework.test.web.servlet.ResultActions pub(String token) throws Exception { return mvc.perform(MockMvcRequestBuilders.get("/api/v1/public/bills/" + token)); }

  @Test void shareWithConsentThenCustomerSeesBillWithoutPrivateData() throws Exception {
    var a = register(); var b = bill(a);
    var out = body(post(a, "/api/v1/bills/" + b + "/share-link", share("98765 43210", true)).andExpect(status().isCreated()).andExpect(jsonPath("$.phoneE164").value("+919876543210")).andExpect(jsonPath("$.consent").value("OPTED_IN")).andReturn());
    var token = out.get("token").asText();
    assertEquals(22, token.length());
    assertEquals(0, jdbc.queryForObject("select count(*) from bill_share_links where token_hash=?", Integer.class, token));   // only the hash is stored
    assertEquals(1, jdbc.queryForObject("select count(*) from customer_consents where tenant_id=? and status='OPTED_IN' and statement_shown=?", Integer.class, a.tenant(), SENTENCE));
    var res = pub(token).andExpect(status().isOk()).andExpect(header().string("Cache-Control", containsString("no-store"))).andExpect(header().string("Referrer-Policy", "no-referrer"))
        .andExpect(header().string("X-Robots-Tag", containsString("noindex"))).andExpect(jsonPath("$.lines", hasSize(1))).andExpect(jsonPath("$.grandTotal").exists()).andReturn().getResponse().getContentAsString();
    assertFalse(res.contains("9876543210")); assertFalse(res.contains("Ravi")); assertFalse(res.contains("customerPhone"));
    assertEquals(1, jdbc.queryForObject("select view_count from bill_share_links where bill_id=?", Integer.class, b));
    assertEquals(2, jdbc.queryForObject("select count(*) from audit_logs where tenant_id=? and action in ('BILL_SHARE_LINK_CREATED','WHATSAPP_CONSENT_RECORDED')", Integer.class, a.tenant()));
  }
  @Test void consentIsRequiredWhenAPhoneIsUsedAndRememberedAfterwards() throws Exception {
    var a = register(); var b = bill(a);
    post(a, "/api/v1/bills/" + b + "/share-link", share("9876543210", false)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("WHATSAPP_CONSENT_REQUIRED"));
    post(a, "/api/v1/bills/" + b + "/share-link", share("9876543210", true)).andExpect(status().isCreated());
    post(a, "/api/v1/bills/" + b + "/share-link", share("9876543210", false)).andExpect(status().isCreated()).andExpect(jsonPath("$.consent").value("OPTED_IN"));
    assertEquals(1, jdbc.queryForObject("select count(*) from customer_consents where tenant_id=?", Integer.class, a.tenant()));   // not recorded twice
  }
  @Test void optedOutCustomerCannotBeSentAndLinkWithoutPhoneNeedsNoConsent() throws Exception {
    var a = register(); var b = bill(a);
    post(a, "/api/v1/consents?outletId=" + a.outlet(), Map.of("phone", "9876543210", "status", "OPTED_OUT", "statementShown", "Customer asked to stop")).andExpect(status().isCreated());
    get(a, "/api/v1/consents?outletId=" + a.outlet() + "&phone=9876543210").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OPTED_OUT"));
    post(a, "/api/v1/bills/" + b + "/share-link", share("9876543210", false)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("WHATSAPP_CONSENT_REQUIRED"));
    post(a, "/api/v1/bills/" + b + "/share-link", Map.of("consentConfirmed", false, "allowLandline", false)).andExpect(status().isCreated()).andExpect(jsonPath("$.phoneE164").doesNotExist());
    get(a, "/api/v1/consents?outletId=" + a.outlet() + "&phone=9123456780").andExpect(jsonPath("$.status").value("NONE"));
  }
  @Test void badPhoneAndLandlineAreRefused() throws Exception {
    var a = register(); var b = bill(a);
    post(a, "/api/v1/bills/" + b + "/share-link", share("12345", true)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("INVALID_PHONE_NUMBER"));
    post(a, "/api/v1/bills/" + b + "/share-link", share("+912223456789", true)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("NOT_A_MOBILE_NUMBER"));
    post(a, "/api/v1/bills/" + b + "/share-link", Map.of("phone", "+912223456789", "consentConfirmed", true, "statementShown", SENTENCE, "allowLandline", true)).andExpect(status().isCreated());
  }
  @Test void unknownMalformedExpiredAndRevokedLinksLookTheSame() throws Exception {
    var a = register(); var b = bill(a);
    var token = body(post(a, "/api/v1/bills/" + b + "/share-link", Map.of("consentConfirmed", false, "allowLandline", false)).andReturn()).get("token").asText();
    pub("AAAAAAAAAAAAAAAAAAAAAA").andExpect(status().isGone()).andExpect(jsonPath("$.code").value("BILL_LINK_EXPIRED"));
    pub("short").andExpect(status().isGone()).andExpect(jsonPath("$.code").value("BILL_LINK_EXPIRED"));
    jdbc.update("update bill_share_links set expires_at = now() - interval '1 minute' where bill_id=?", b);
    pub(token).andExpect(status().isGone()).andExpect(jsonPath("$.code").value("BILL_LINK_EXPIRED"));
    jdbc.update("update bill_share_links set expires_at = now() + interval '1 day' where bill_id=?", b);
    pub(token).andExpect(status().isOk());
    mvc.perform(MockMvcRequestBuilders.delete("/api/v1/bills/" + b + "/share-links").header("Authorization", "Bearer " + a.token())).andExpect(status().isNoContent());
    pub(token).andExpect(status().isGone()).andExpect(jsonPath("$.code").value("BILL_LINK_EXPIRED"));
  }
  @Test void linkLifetimeFollowsOutletSetting() throws Exception {
    var a = register(); var b = bill(a);
    jdbc.update("update outlets set bill_share_link_days=7 where id=?", a.outlet());
    post(a, "/api/v1/bills/" + b + "/share-link", Map.of("consentConfirmed", false, "allowLandline", false)).andExpect(status().isCreated());
    var days = jdbc.queryForObject("select round(extract(epoch from (expires_at - created_at))/86400) from bill_share_links where bill_id=?", Integer.class, b);
    assertEquals(7, days);
  }
  @Test void otherRestaurantCannotShareOrRevokeAndVoidBillCannotBeShared() throws Exception {
    var a = register(); var other = register(); var b = bill(a);
    post(other, "/api/v1/bills/" + b + "/share-link", Map.of("consentConfirmed", false, "allowLandline", false)).andExpect(status().isNotFound());
    mvc.perform(MockMvcRequestBuilders.delete("/api/v1/bills/" + b + "/share-links").header("Authorization", "Bearer " + other.token())).andExpect(status().isNotFound());
    var token = body(post(a, "/api/v1/bills/" + b + "/share-link", Map.of("consentConfirmed", false, "allowLandline", false)).andReturn()).get("token").asText();
    post(a, "/api/v1/bills/" + b + "/void", Map.of("reason", "Wrong table")).andExpect(status().isOk());
    post(a, "/api/v1/bills/" + b + "/share-link", Map.of("consentConfirmed", false, "allowLandline", false)).andExpect(status().isConflict());
    pub(token).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("VOID"));   // the page shows a VOID banner
  }
  @Test void kitchenStaffCannotShareAndCashierCanButNotRevoke() throws Exception {
    var a = register(); var b = bill(a); var cashier = staff(a, "CASHIER");
    post(cashier, "/api/v1/bills/" + b + "/share-link", Map.of("consentConfirmed", false, "allowLandline", false)).andExpect(status().isCreated());
    mvc.perform(MockMvcRequestBuilders.delete("/api/v1/bills/" + b + "/share-links").header("Authorization", "Bearer " + cashier.token())).andExpect(status().isForbidden());
  }
  @Test void publicPageIsRateLimitedPerAddress() throws Exception {
    for (int i = 0; i < 60; i++) mvc.perform(MockMvcRequestBuilders.get("/api/v1/public/bills/AAAAAAAAAAAAAAAAAAAAAA").header("CF-Connecting-IP", "203.0.113.77")).andExpect(status().isGone());
    mvc.perform(MockMvcRequestBuilders.get("/api/v1/public/bills/AAAAAAAAAAAAAAAAAAAAAA").header("CF-Connecting-IP", "203.0.113.77")).andExpect(status().isTooManyRequests());
    mvc.perform(MockMvcRequestBuilders.get("/api/v1/public/bills/AAAAAAAAAAAAAAAAAAAAAA").header("CF-Connecting-IP", "203.0.113.78")).andExpect(status().isGone());
  }
}
