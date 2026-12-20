package app.galla.insights;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/** One JSON POST with a single retry for network trouble and server errors. Never puts the response body or the key in an error. */
final class AiHttp {
  private AiHttp() {}
  static JsonNode post(HttpClient http, ObjectMapper om, String url, Map<String, String> headers, Object body, Duration timeout) {
    String payload;
    try { payload = om.writeValueAsString(body); } catch (IOException e) { throw new AiClient.Unavailable("Could not build the AI request"); }
    for (int attempt = 0; ; attempt++) {
      var req = HttpRequest.newBuilder(URI.create(url)).timeout(timeout).header("content-type", "application/json");
      headers.forEach(req::header);
      try {
        HttpResponse<String> r = http.send(req.POST(HttpRequest.BodyPublishers.ofString(payload)).build(), HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() / 100 == 2) return om.readTree(r.body());
        if (r.statusCode() >= 500 && attempt == 0) continue;
        throw new AiClient.Unavailable("The AI service answered with status " + r.statusCode());
      } catch (IOException e) {
        if (attempt == 0) continue;
        throw new AiClient.Unavailable("The AI service could not be reached");
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new AiClient.Unavailable("The AI request was interrupted");
      }
    }
  }
}
