package app.galla.insights;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The Claude Messages API. */
final class AnthropicAiClient implements AiClient {
  private final HttpClient http; private final ObjectMapper om; private final String base, key, model; private final Duration timeout;
  AnthropicAiClient(HttpClient http, ObjectMapper om, String base, String key, String model, Duration timeout) {
    this.http = http; this.om = om; this.base = base.replaceAll("/+$", ""); this.key = key; this.model = model; this.timeout = timeout;
  }
  @Override public boolean configured() { return true; }

  @Override public Reply chatWithImage(String system, String text, String mediaType, String base64) {
    var content = List.of(Map.of("type", "image", "source", Map.of("type", "base64", "media_type", mediaType, "data", base64)), Map.of("type", "text", "text", text));
    var body = new LinkedHashMap<String, Object>();
    body.put("model", model); body.put("max_tokens", 4096); body.put("system", system); body.put("messages", List.of(Map.of("role", "user", "content", content)));
    JsonNode r = AiHttp.post(http, om, base + "/v1/messages", Map.of("x-api-key", key, "anthropic-version", "2023-06-01"), body, timeout.multipliedBy(2));
    var out = new StringBuilder();
    for (var b : r.path("content")) if ("text".equals(b.path("type").asText())) out.append(b.path("text").asText());
    return new Reply(out.toString().trim(), List.of(), r.path("usage").path("input_tokens").asInt(0), r.path("usage").path("output_tokens").asInt(0));
  }
  @Override public Reply chat(String system, List<Turn> turns, List<ToolSpec> tools) {
    var msgs = new ArrayList<Map<String, Object>>();
    for (var t : turns) {
      switch (t.role()) {
        case "user" -> msgs.add(Map.of("role", "user", "content", t.text()));
        case "assistant" -> {
          var blocks = new ArrayList<Map<String, Object>>();
          if (t.text() != null && !t.text().isBlank()) blocks.add(Map.of("type", "text", "text", t.text()));
          for (var c : t.calls()) blocks.add(Map.of("type", "tool_use", "id", c.id(), "name", c.name(), "input", c.args()));
          msgs.add(Map.of("role", "assistant", "content", blocks));
        }
        default -> msgs.add(Map.of("role", "user", "content", t.results().stream().map(r -> Map.<String, Object>of("type", "tool_result", "tool_use_id", r.callId(), "content", r.content())).toList()));
      }
    }
    var body = new LinkedHashMap<String, Object>();
    body.put("model", model); body.put("max_tokens", 1024); body.put("system", system); body.put("messages", msgs);
    if (!tools.isEmpty()) body.put("tools", tools.stream().map(s -> Map.of("name", s.name(), "description", s.description(), "input_schema", s.schema())).toList());
    JsonNode r = AiHttp.post(http, om, base + "/v1/messages", Map.of("x-api-key", key, "anthropic-version", "2023-06-01"), body, timeout);
    var text = new StringBuilder(); var calls = new ArrayList<ToolCall>();
    for (var b : r.path("content")) {
      if ("text".equals(b.path("type").asText())) text.append(b.path("text").asText());
      else if ("tool_use".equals(b.path("type").asText())) calls.add(new ToolCall(b.path("id").asText(), b.path("name").asText(), om.convertValue(b.path("input"), new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {})));
    }
    return new Reply(text.toString().trim(), calls, r.path("usage").path("input_tokens").asInt(0), r.path("usage").path("output_tokens").asInt(0));
  }
}
