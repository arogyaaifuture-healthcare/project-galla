package app.galla.insights;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Any OpenAI-compatible chat endpoint: OpenAI, Groq, OpenRouter, or a model the restaurant runs itself (Ollama, vLLM). */
final class OpenAiCompatAiClient implements AiClient {
  private final HttpClient http; private final ObjectMapper om; private final String base, key, model, reasoningEffort; private final Duration timeout; private final int imageMaxTokens;
  OpenAiCompatAiClient(HttpClient http, ObjectMapper om, String base, String key, String model, Duration timeout) { this(http, om, base, key, model, timeout, "", 4096); }
  /** reasoningEffort (for example "none" or "low") is sent only when set: some providers, Gemini among them, otherwise spend the answer length on thinking. */
  OpenAiCompatAiClient(HttpClient http, ObjectMapper om, String base, String key, String model, Duration timeout, String reasoningEffort, int imageMaxTokens) {
    this.http = http; this.om = om; this.base = base.replaceAll("/+$", ""); this.key = key; this.model = model; this.timeout = timeout;
    this.reasoningEffort = reasoningEffort == null ? "" : reasoningEffort.trim(); this.imageMaxTokens = Math.max(1024, imageMaxTokens);
  }
  @Override public boolean configured() { return true; }

  @Override public Reply chatWithImage(String system, String text, String mediaType, String base64) {
    var content = List.of(Map.of("type", "text", "text", text), Map.of("type", "image_url", "image_url", Map.of("url", "data:" + mediaType + ";base64," + base64)));
    var body = new LinkedHashMap<String, Object>();
    body.put("model", model); body.put("max_tokens", imageMaxTokens);
    if (!reasoningEffort.isEmpty()) body.put("reasoning_effort", reasoningEffort);
    body.put("messages", List.of(Map.of("role", "system", "content", system), Map.of("role", "user", "content", content)));
    var headers = key.isBlank() ? Map.<String, String>of() : Map.of("authorization", "Bearer " + key);
    JsonNode r = AiHttp.post(http, om, base + "/chat/completions", headers, body, timeout.multipliedBy(2));
    return new Reply(r.path("choices").path(0).path("message").path("content").asText("").trim(), List.of(), r.path("usage").path("prompt_tokens").asInt(0), r.path("usage").path("completion_tokens").asInt(0));
  }
  @Override public Reply chat(String system, List<Turn> turns, List<ToolSpec> tools) {
    var msgs = new ArrayList<Map<String, Object>>();
    msgs.add(Map.of("role", "system", "content", system));
    for (var t : turns) {
      switch (t.role()) {
        case "user" -> msgs.add(Map.of("role", "user", "content", t.text()));
        case "assistant" -> {
          var m = new LinkedHashMap<String, Object>(); m.put("role", "assistant"); m.put("content", t.text() == null ? "" : t.text());
          if (!t.calls().isEmpty()) m.put("tool_calls", t.calls().stream().map(c -> Map.of("id", c.id(), "type", "function", "function", Map.of("name", c.name(), "arguments", json(c.args())))).toList());
          msgs.add(m);
        }
        default -> t.results().forEach(r -> msgs.add(Map.of("role", "tool", "tool_call_id", r.callId(), "content", r.content())));
      }
    }
    var body = new LinkedHashMap<String, Object>();
    body.put("model", model); body.put("max_tokens", 1024); body.put("messages", msgs);
    if (!tools.isEmpty()) body.put("tools", tools.stream().map(s -> Map.of("type", "function", "function", Map.of("name", s.name(), "description", s.description(), "parameters", s.schema()))).toList());
    var headers = key.isBlank() ? Map.<String, String>of() : Map.of("authorization", "Bearer " + key);
    JsonNode r = AiHttp.post(http, om, base + "/chat/completions", headers, body, timeout);
    var msg = r.path("choices").path(0).path("message"); var calls = new ArrayList<ToolCall>();
    for (var c : msg.path("tool_calls")) calls.add(new ToolCall(c.path("id").asText(), c.path("function").path("name").asText(), args(c.path("function").path("arguments").asText("{}"))));
    return new Reply(msg.path("content").asText("").trim(), calls, r.path("usage").path("prompt_tokens").asInt(0), r.path("usage").path("completion_tokens").asInt(0));
  }
  private String json(Object o) { try { return om.writeValueAsString(o); } catch (IOException e) { return "{}"; } }
  private Map<String, Object> args(String s) { try { return om.readValue(s, new TypeReference<Map<String, Object>>() {}); } catch (IOException e) { return Map.of(); } }
}
