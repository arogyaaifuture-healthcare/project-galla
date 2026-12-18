package app.galla.whatsapp;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Sends a template message through Meta's WhatsApp Cloud API. Only used when the server has the credentials. */
@Component
class MetaWhatsappSender implements WhatsappSender {
  private final WhatsappSettings cfg; private final ObjectMapper om;
  private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
  MetaWhatsappSender(WhatsappSettings cfg, ObjectMapper om) { this.cfg = cfg; this.om = om; }

  @Override public Result send(String to, String template, String lang, List<String> params) {
    try {
      var parameters = new ArrayList<Map<String, String>>();
      for (var p : params) parameters.add(Map.of("type", "text", "text", p));
      var body = new LinkedHashMap<String, Object>();
      body.put("messaging_product", "whatsapp"); body.put("to", to.startsWith("+") ? to.substring(1) : to); body.put("type", "template");
      body.put("template", Map.of("name", template, "language", Map.of("code", lang), "components", List.of(Map.of("type", "body", "parameters", parameters))));
      var req = HttpRequest.newBuilder(URI.create(cfg.apiBase() + "/" + cfg.phoneNumberId() + "/messages")).timeout(Duration.ofSeconds(20))
          .header("Authorization", "Bearer " + cfg.token()).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(om.writeValueAsString(body))).build();
      var res = http.send(req, HttpResponse.BodyHandlers.ofString());
      var json = res.body() == null || res.body().isBlank() ? om.createObjectNode() : om.readTree(res.body());
      if (res.statusCode() / 100 == 2) {
        var id = json.at("/messages/0/id").asText("");
        return id.isEmpty() ? Result.retryLater("Meta answered without a message id") : Result.sent(id);
      }
      var err = "HTTP " + res.statusCode() + ": " + json.at("/error/message").asText("no details");
      return res.statusCode() == 429 || res.statusCode() / 100 == 5 ? Result.retryLater(err) : Result.refused(err);
    } catch (InterruptedException e) { Thread.currentThread().interrupt(); return Result.retryLater("interrupted");
    } catch (Exception e) { return Result.retryLater(e.toString()); }
  }
}
