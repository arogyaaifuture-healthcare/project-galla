package app.galla;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** A customer rates the visit from the bill page; the owner reads it; only happy customers are sent to Google. */
class FeedbackApiTest extends TenantApiBase {
  ResultActions put(Acct a, String url, Object body) throws Exception { return mvc.perform(MockMvcRequestBuilders.put(url).header("Authorization", "Bearer " + a.token()).contentType(MediaType.APPLICATION_JSON).content(json(body))); }
  ResultActions pubGet(String token) throws Exception { return mvc.perform(MockMvcRequestBuilders.get("/api/v1/public/bills/" + token + "/feedback")); }
  ResultActions pubPost(String token, Object body) throws Exception { return mvc.perform(MockMvcRequestBuilders.post("/api/v1/public/bills/" + token + "/feedback").contentType(MediaType.APPLICATION_JSON).content(json(body))); }

  String link(Acct a) throws Exception {
    var cat = id(post(a, "/api/v1/menu/categories", Map.of("outletId", a.outlet(), "name", "Mains")).andExpect(status().isCreated()));
    var item = id(post(a, "/api/v1/menu/items", Map.of("outletId", a.outlet(), "categoryId", cat, "name", "Paneer", "basePrice", "200.00")).andExpect(status().isCreated()));
    var o = id(post(a, "/api/v1/orders", Map.of("outletId", a.outlet(), "orderType", "TAKEAWAY")).andExpect(status().isCreated()));
    post(a, "/api/v1/orders/" + o + "/items", Map.of("menuItemId", item, "quantity", "1")).andExpect(status().isCreated());
    UUID b = id(post(a, "/api/v1/orders/" + o + "/bills", Map.of("customerName", "Ravi")).andExpect(status().isCreated()));
    return body(post(a, "/api/v1/bills/" + b + "/share-link", Map.of("consentConfirmed", false, "allowLandline", false)).andExpect(status().isCreated()).andReturn()).get("token").asText();
  }

  @Test void happyCustomerGetsTheReviewLinkAndCanAnswerOnlyOnce() throws Exception {
    var a = register(); var token = link(a);
    put(a, "/api/v1/feedback/review-link?outletId=" + a.outlet(), Map.of("url", "https://g.page/r/abc123/review")).andExpect(status().isOk()).andExpect(jsonPath("$.url").value("https://g.page/r/abc123/review"));
    pubGet(token).andExpect(status().isOk()).andExpect(jsonPath("$.given").value(false)).andExpect(jsonPath("$.reviewUrl").doesNotExist());
    pubPost(token, Map.of("rating", 5, "comment", "Loved it")).andExpect(status().isOk()).andExpect(jsonPath("$.given").value(true)).andExpect(jsonPath("$.reviewUrl").value("https://g.page/r/abc123/review"));
    pubPost(token, Map.of("rating", 1)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FEEDBACK_ALREADY_GIVEN"));
    pubGet(token).andExpect(jsonPath("$.given").value(true)).andExpect(jsonPath("$.rating").value(5));
  }

  @Test void unhappyCustomerIsNotSentToGoogleAndOwnerSeesTheComment() throws Exception {
    var a = register(); var token = link(a);
    put(a, "/api/v1/feedback/review-link?outletId=" + a.outlet(), Map.of("url", "https://g.page/r/abc123/review")).andExpect(status().isOk());
    pubPost(token, Map.of("rating", 2, "comment", "Cold food")).andExpect(status().isOk()).andExpect(jsonPath("$.reviewUrl").doesNotExist());
    get(a, "/api/v1/feedback?outletId=" + a.outlet() + "&days=30").andExpect(status().isOk()).andExpect(jsonPath("$.count").value(1)).andExpect(jsonPath("$.average").value("2.0"))
        .andExpect(jsonPath("$.stars[1]").value(1)).andExpect(jsonPath("$.recent[0].comment").value("Cold food")).andExpect(jsonPath("$.recent[0].billNumber").exists());
  }

  @Test void ratingsAreValidatedAndOtherLinksRefused() throws Exception {
    var a = register(); var token = link(a);
    pubPost(token, Map.of("rating", 6)).andExpect(status().isUnprocessableEntity());
    pubPost(token, Map.of("rating", 0)).andExpect(status().isUnprocessableEntity());
    pubPost("AAAAAAAAAAAAAAAAAAAAAA", Map.of("rating", 5)).andExpect(status().isGone());
    for (var bad : new String[] { "http://g.page/r/x", "https://evil.example.com/review", "https://google.com.evil.example/x", "javascript:alert(1)", "https://user@g.page/x" })
      put(a, "/api/v1/feedback/review-link?outletId=" + a.outlet(), Map.of("url", bad)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("REVIEW_LINK_INVALID"));
    put(a, "/api/v1/feedback/review-link?outletId=" + a.outlet(), Map.of("url", "")).andExpect(status().isOk());
  }

  @Test void cashierCannotReadFeedbackAndAnotherRestaurantCannotSeeIt() throws Exception {
    var a = register(); link(a);
    var cashier = staff(a, "CASHIER");
    get(cashier, "/api/v1/feedback?outletId=" + a.outlet()).andExpect(status().isForbidden());
    var other = register();
    get(other, "/api/v1/feedback?outletId=" + a.outlet()).andExpect(status().isNotFound());
    put(other, "/api/v1/feedback/review-link?outletId=" + a.outlet(), Map.of("url", "https://g.page/r/x")).andExpect(status().isNotFound());
  }
}
