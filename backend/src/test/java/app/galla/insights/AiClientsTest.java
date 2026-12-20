package app.galla.insights;

import static org.junit.jupiter.api.Assertions.*;

import app.galla.insights.AiClient.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The two provider adapters against a local stand-in server: request shape, reply reading, retries, and that errors never carry the key. */
class AiClientsTest {
  static final ObjectMapper OM = new ObjectMapper();
  HttpServer server; String base; final List<String> paths = new ArrayList<>(); final List<Map<String, String>> headers = new ArrayList<>(); final List<JsonNode> bodies = new ArrayList<>();
  volatile int status = 200; volatile String reply = "{}"; final AtomicInteger hits = new AtomicInteger(); volatile int failFirst = 0;
  static final List<ToolSpec> TOOLS = List.of(new ToolSpec("top_items", "Best sellers", Map.of("type", "object", "properties", Map.of())));
  static final List<Turn> TURNS = List.of(Turn.user("kal ki sale?"), Turn.assistant("", List.of(new ToolCall("c1", "top_items", Map.of("from", "2026-12-01")))), Turn.tool(List.of(new ToolResult("c1", "Rows: []"))));

  @BeforeEach void start() throws Exception {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/", ex -> {
      var raw = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      paths.add(ex.getRequestURI().getPath()); bodies.add(OM.readTree(raw));
      var h = new java.util.HashMap<String, String>(); ex.getRequestHeaders().forEach((k, v) -> h.put(k.toLowerCase(), v.get(0))); headers.add(h);
      int code = hits.incrementAndGet() <= failFirst ? 500 : status; var out = reply.getBytes(StandardCharsets.UTF_8);
      ex.getResponseHeaders().add("content-type", "application/json"); ex.sendResponseHeaders(code, out.length); ex.getResponseBody().write(out); ex.close();
    });
    server.start(); base = "http://127.0.0.1:" + server.getAddress().getPort();
  }
  @AfterEach void stop() { server.stop(0); }
  AnthropicAiClient claude(String key) { return new AnthropicAiClient(HttpClient.newHttpClient(), OM, base + "/", key, "claude-haiku-5-5", Duration.ofSeconds(5)); }
  OpenAiCompatAiClient openai(String key) { return new OpenAiCompatAiClient(HttpClient.newHttpClient(), OM, base + "/v1", key, "llama3.1", Duration.ofSeconds(5)); }

  @Test void claudeRequestAndReplyAreMapped() throws Exception {
    reply = "{\"content\":[{\"type\":\"text\",\"text\":\"Namaste\"},{\"type\":\"tool_use\",\"id\":\"tu1\",\"name\":\"top_items\",\"input\":{\"from\":\"2026-12-01\"}}],\"usage\":{\"input_tokens\":12,\"output_tokens\":7}}";
    var r = claude("sk-secret").chat("be exact", TURNS, TOOLS);
    assertEquals("Namaste", r.text()); assertEquals(1, r.calls().size()); assertEquals("tu1", r.calls().get(0).id()); assertEquals("top_items", r.calls().get(0).name()); assertEquals("2026-12-01", r.calls().get(0).args().get("from"));
    assertEquals(12, r.inputTokens()); assertEquals(7, r.outputTokens());
    assertEquals("/v1/messages", paths.get(0)); assertEquals("sk-secret", headers.get(0).get("x-api-key")); assertEquals("2023-06-01", headers.get(0).get("anthropic-version"));
    var b = bodies.get(0);
    assertEquals("claude-haiku-5-5", b.path("model").asText()); assertEquals("be exact", b.path("system").asText()); assertEquals("object", b.path("tools").path(0).path("input_schema").path("type").asText());
    assertEquals("tool_use", b.path("messages").path(1).path("content").path(0).path("type").asText());
    assertEquals("tool_result", b.path("messages").path(2).path("content").path(0).path("type").asText()); assertEquals("c1", b.path("messages").path(2).path("content").path(0).path("tool_use_id").asText());
  }
  @Test void openAiRequestAndReplyAreMapped() throws Exception {
    reply = "{\"choices\":[{\"message\":{\"content\":null,\"tool_calls\":[{\"id\":\"c9\",\"type\":\"function\",\"function\":{\"name\":\"voids\",\"arguments\":\"{\\\"from\\\":\\\"2026-12-01\\\"}\"}}]}}],\"usage\":{\"prompt_tokens\":3,\"completion_tokens\":4}}";
    var r = openai("k-1").chat("be exact", TURNS, TOOLS);
    assertEquals("", r.text()); assertEquals("voids", r.calls().get(0).name()); assertEquals("2026-12-01", r.calls().get(0).args().get("from")); assertEquals(3, r.inputTokens()); assertEquals(4, r.outputTokens());
    assertEquals("/v1/chat/completions", paths.get(0)); assertEquals("Bearer k-1", headers.get(0).get("authorization"));
    var m = bodies.get(0).path("messages");
    assertEquals("system", m.path(0).path("role").asText()); assertEquals("function", m.path(2).path("tool_calls").path(0).path("type").asText());
    assertEquals("tool", m.path(3).path("role").asText()); assertEquals("c1", m.path(3).path("tool_call_id").asText());
    assertEquals("function", bodies.get(0).path("tools").path(0).path("type").asText());
  }
  @Test void aSelfHostedModelNeedsNoKey() throws Exception {
    reply = "{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}";
    assertEquals("ok", openai("").chat("s", List.of(Turn.user("hi")), List.of()).text());
    assertNull(headers.get(0).get("authorization"));
    assertFalse(bodies.get(0).has("tools"));
  }
  @Test void aServerErrorIsRetriedOnceThenSucceeds() {
    failFirst = 1; reply = "{\"content\":[{\"type\":\"text\",\"text\":\"fine\"}],\"usage\":{}}";
    assertEquals("fine", claude("k").chat("s", List.of(Turn.user("hi")), List.of()).text()); assertEquals(2, hits.get());
  }
  @Test void refusalsBecomeUnavailableAndNeverCarryTheKeyOrTheBody() {
    status = 401; reply = "{\"error\":\"bad key sk-secret-123\"}";
    var e = assertThrows(Unavailable.class, () -> claude("sk-secret-123").chat("s", List.of(Turn.user("hi")), List.of()));
    assertTrue(e.getMessage().contains("401")); assertFalse(e.getMessage().contains("sk-secret")); assertEquals(1, hits.get(), "a refusal is not retried");
    failFirst = 5; status = 200;
    assertThrows(Unavailable.class, () -> claude("k").chat("s", List.of(Turn.user("hi")), List.of()));
  }
  @Test void unreachableServerIsUnavailable() {
    server.stop(0);
    assertThrows(Unavailable.class, () -> claude("k").chat("s", List.of(Turn.user("hi")), List.of()));
  }

  @Test void configPicksTheProviderAndStaysOffUntilSetUp() {
    var cfg = new AiConfig();
    assertFalse(cfg.aiClient(OM, false, "anthropic", "k", "", "", 30).configured(), "switched off");
    assertFalse(cfg.aiClient(OM, true, "anthropic", "", "", "", 30).configured(), "no key");
    assertTrue(cfg.aiClient(OM, true, "anthropic", "k", "", "", 30) instanceof AnthropicAiClient);
    assertFalse(cfg.aiClient(OM, true, "openai", "k", "", "", 30).configured(), "an OpenAI-style provider needs a model");
    assertFalse(cfg.aiClient(OM, true, "openai", "", "llama3.1", "", 30).configured(), "no key and no address");
    assertTrue(cfg.aiClient(OM, true, "openai", "", "llama3.1", "http://localhost:11434/v1", 30) instanceof OpenAiCompatAiClient, "a model on the restaurant's own machine");
  }
}
