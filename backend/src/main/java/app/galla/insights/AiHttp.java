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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** One JSON POST with a single retry for network trouble and server errors. Never puts the response body or the key in an error. */
final class AiHttp {
  private static final Logger LOG = LoggerFactory.getLogger(AiHttp.class);
  private AiHttp() {}
  /** The provider's short error code (for example NOT_FOUND or RESOURCE_EXHAUSTED), never its message or anything that could hold a key. */
  private static String errorCode(ObjectMapper om, String body) {
    try { var s = om.readTree(body).path("error").path("status").asText(""); return s.matches("[A-Za-z_]{1,40}") ? s : ""; } catch (IOException | RuntimeException e) { return ""; }
  }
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
        LOG.warn("AI provider {} answered {} {}", URI.create(url).getHost(), r.statusCode(), errorCode(om, r.body()));
        throw new AiClient.Unavailable("The AI service answered with status " + r.statusCode(), r.statusCode(), (r.statusCode() + " " + errorCode(om, r.body())).trim());
      } catch (java.net.http.HttpTimeoutException e) {
        // A slow answer is not retried: a second wait would run past the 100 seconds the internet side allows, and the person would only see an empty error.
        LOG.warn("AI provider {} did not answer within {} seconds", URI.create(url).getHost(), timeout.toSeconds());
        throw new AiClient.Unavailable("The AI service took too long to answer", 0, "timed out");
      } catch (IOException e) {
        LOG.warn("AI provider {} could not be reached ({}, attempt {})", URI.create(url).getHost(), e.getClass().getSimpleName(), attempt + 1);
        if (attempt == 0) continue;
        throw new AiClient.Unavailable("The AI service could not be reached", 0, "no connection " + e.getClass().getSimpleName());
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new AiClient.Unavailable("The AI request was interrupted");
      }
    }
  }
}
