package app.galla.insights;

import static org.junit.jupiter.api.Assertions.*;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.insights.MenuReaderDtos.MenuReadIn;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Photo to menu: the model's answer is parsed strictly, the reader limits use, and both provider adapters send the picture. */
class MenuReaderTest {
  static final ObjectMapper OM = new ObjectMapper();
  static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-23T04:00:00Z"), ZoneOffset.UTC);
  final List<AuditEvent> events = new ArrayList<>();
  final AuditLog audit = new AuditLog() {
    @Override public void record(AuditEvent e) { events.add(e); }
    @Override public List<Map<String, Object>> recent(UUID t, int limit, String action) { return List.of(); }
  };
  static AiClient fake(String text) {
    return new AiClient() {
      @Override public boolean configured() { return true; }
      @Override public Reply chat(String s, List<Turn> t, List<ToolSpec> tools) { throw new Unavailable("no"); }
      @Override public Reply chatWithImage(String s, String q, String type, String b64) { return new Reply(text, List.of(), 1, 1); }
    };
  }
  DefaultMenuReaderService svc(AiClient ai, int perHour) { return new DefaultMenuReaderService(ai, audit, CLOCK, OM, perHour); }
  static final MenuReadIn PIC = new MenuReadIn("image/jpeg", "AAAA");

  @Test void onlyWellFormedDishesWithSanePricesSurvive() {
    var text = "Here you go: {\"categories\":[{\"name\":\"Starters\",\"items\":[{\"name\":\"Paneer  Tikka\",\"price\":\"₹220\",\"veg\":true},{\"name\":\"Chicken 65\",\"price\":180.5,\"veg\":false},"
        + "{\"name\":\"Mystery\",\"price\":null},{\"name\":\"\",\"price\":50},{\"name\":\"Free\",\"price\":-1},{\"name\":\"Huge\",\"price\":9999999},{\"name\":\"Soup\",\"price\":90}]},{\"name\":\"Empty\",\"items\":[]},{\"name\":\"\",\"items\":[{\"name\":\"Tea\",\"price\":20}]}]} thanks";
    var d = svc(fake(text), 6).read(UUID.randomUUID(), UUID.randomUUID(), PIC);
    assertEquals(4, d.itemCount()); assertEquals(2, d.categories().size());
    var s = d.categories().get(0).items();
    assertEquals("Paneer Tikka", s.get(0).name()); assertEquals("220.00", s.get(0).price().toPlainString()); assertEquals("VEG", s.get(0).foodType());
    assertEquals("NON_VEG", s.get(1).foodType()); assertEquals("180.50", s.get(1).price().toPlainString()); assertNull(s.get(2).foodType());
    assertEquals("Menu", d.categories().get(1).name());
    assertEquals("MENU_PHOTO_READ", events.get(0).action());
  }

  @Test void notAMenuIsAClearMessageAndNothingIsInvented() {
    var s = svc(fake("I cannot see a menu"), 6); var t = UUID.randomUUID();
    assertEquals("MENU_NOT_READ", assertThrows(ApiException.class, () -> s.read(t, t, PIC)).code());
    assertEquals("MENU_NOT_READ", assertThrows(ApiException.class, () -> svc(fake("{ not json }"), 6).read(t, t, PIC)).code());
    assertEquals(0, svc(fake("{\"categories\":[]}"), 6).read(t, t, PIC).itemCount());
  }

  @Test void itemsAreCappedAndBadPicturesRefused() {
    var sb = new StringBuilder("{\"categories\":[{\"name\":\"All\",\"items\":[");
    for (int i = 0; i < 400; i++) sb.append(i == 0 ? "" : ",").append("{\"name\":\"D").append(i).append("\",\"price\":10}");
    var d = svc(fake(sb.append("]}]}").toString()), 6).read(UUID.randomUUID(), UUID.randomUUID(), PIC);
    assertEquals(300, d.itemCount());
    var t = UUID.randomUUID();
    assertEquals("BAD_IMAGE", assertThrows(ApiException.class, () -> svc(fake("{}"), 6).read(t, t, new MenuReadIn("image/png", "***not base64***"))).code());
  }

  @Test void useIsLimitedPerRestaurantPerHour() {
    var s = svc(fake("{\"categories\":[]}"), 2); var a = UUID.randomUUID();
    s.read(a, a, PIC); s.read(a, a, PIC);
    assertEquals("MENU_PHOTO_LIMIT", assertThrows(ApiException.class, () -> s.read(a, a, PIC)).code());
    s.read(UUID.randomUUID(), a, PIC);
  }

  @Test void offAndUnavailableAreExplained() {
    var t = UUID.randomUUID();
    var off = svc(new NoAiClient(), 6); assertFalse(off.available());
    assertEquals("AI_OFF", assertThrows(ApiException.class, () -> off.read(t, t, PIC)).code());
    var cannot = svc(new AiClient() {
      @Override public boolean configured() { return true; }
      @Override public Reply chat(String s, List<Turn> x, List<ToolSpec> tools) { throw new Unavailable("no"); }
    }, 6);
    assertEquals("AI_UNAVAILABLE", assertThrows(ApiException.class, () -> cannot.read(t, t, PIC)).code());
  }

  @Test void bothProvidersSendThePictureAndReadTheText() throws Exception {
    var bodies = new ArrayList<JsonNode>(); var paths = new ArrayList<String>(); var reply = new String[] { "" };
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/", ex -> {
      bodies.add(OM.readTree(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8))); paths.add(ex.getRequestURI().getPath());
      var out = reply[0].getBytes(StandardCharsets.UTF_8); ex.getResponseHeaders().add("content-type", "application/json"); ex.sendResponseHeaders(200, out.length); ex.getResponseBody().write(out); ex.close();
    });
    server.start();
    try {
      var base = "http://127.0.0.1:" + server.getAddress().getPort(); var http = HttpClient.newHttpClient();
      reply[0] = "{\"content\":[{\"type\":\"text\",\"text\":\"{\\\"categories\\\":[]}\"}],\"usage\":{\"input_tokens\":5,\"output_tokens\":2}}";
      var a = new AnthropicAiClient(http, OM, base, "k", "m", Duration.ofSeconds(5)).chatWithImage("sys", "ask", "image/png", "QUJD");
      assertEquals("{\"categories\":[]}", a.text()); assertEquals("/v1/messages", paths.get(0));
      var block = bodies.get(0).path("messages").path(0).path("content").path(0);
      assertEquals("image", block.path("type").asText()); assertEquals("QUJD", block.path("source").path("data").asText()); assertEquals("image/png", block.path("source").path("media_type").asText());
      reply[0] = "{\"choices\":[{\"message\":{\"content\":\"hello\"}}],\"usage\":{\"prompt_tokens\":3,\"completion_tokens\":1}}";
      var o = new OpenAiCompatAiClient(http, OM, base, "", "m", Duration.ofSeconds(5)).chatWithImage("sys", "ask", "image/jpeg", "QUJD");
      assertEquals("hello", o.text()); assertEquals("/chat/completions", paths.get(1));
      assertEquals("data:image/jpeg;base64,QUJD", bodies.get(1).path("messages").path(1).path("content").path(1).path("image_url").path("url").asText());
    } finally { server.stop(0); }
  }

  @Test void sizesStayAsTheirOwnLinesAndUnsureLinesAreFlagged() {
    var d = svc(fake("{\"categories\":[{\"name\":\"Starters\",\"items\":[{\"name\":\"Paneer Tikka (Half)\",\"price\":150,\"veg\":true,\"check\":false},{\"name\":\"Paneer Tikka (Full)\",\"price\":280,\"veg\":true},{\"name\":\"Mnchow Soup\",\"price\":90,\"veg\":null,\"check\":true}]}]}"), 6).read(UUID.randomUUID(), UUID.randomUUID(), PIC);
    var i = d.categories().get(0).items();
    assertEquals(3, d.itemCount()); assertEquals("150.00", i.get(0).price().toPlainString()); assertEquals("280.00", i.get(1).price().toPlainString());
    assertFalse(i.get(0).check()); assertFalse(i.get(1).check()); assertTrue(i.get(2).check()); assertNull(i.get(2).foodType());
  }

  @Test void theReaderIsToldToCopyAndNeverGuess() {
    var seen = new String[2];
    var ai = new AiClient() {
      @Override public boolean configured() { return true; }
      @Override public Reply chat(String s, List<Turn> t, List<ToolSpec> tools) { throw new Unavailable("no"); }
      @Override public Reply chatWithImage(String s, String q, String type, String b64) { seen[0] = s; seen[1] = q; return new Reply("{\"categories\":[]}", List.of(), 1, 1); }
    };
    svc(ai, 6).read(UUID.randomUUID(), UUID.randomUUID(), PIC);
    assertTrue(seen[0].contains("never add, guess, translate or correct"));
    assertTrue(seen[1].contains("Never pick one price")); assertTrue(seen[1].contains("never guess a price")); assertTrue(seen[1].contains("Do not decide from the dish name"));
  }

  @Test void menuPhotosCanUseTheirOwnFreeProviderAndOnlyWhenFullySet() {
    var cfg = new AiConfig();
    assertFalse(cfg.menuAiOverride(OM, "openai", "", "m", "", "", 8192, 30).client().configured());
    assertFalse(cfg.menuAiOverride(OM, "openai", "key", "", "", "", 8192, 30).client().configured());
    assertTrue(cfg.menuAiOverride(OM, "openai", "key", "gemini-flash", "", "none", 8192, 30).client().configured());
    assertTrue(cfg.menuAiOverride(OM, "anthropic", "key", "claude-haiku-5-5", "", "", 8192, 30).client().configured());
    var main = fake("{\"categories\":[{\"name\":\"Main\",\"items\":[{\"name\":\"Tea\",\"price\":10}]}]}");
    var own = new AiConfig.MenuAiOverride(fake("{\"categories\":[{\"name\":\"Own\",\"items\":[{\"name\":\"Tea\",\"price\":10}]}]}"));
    assertEquals("Own", new DefaultMenuReaderService(main, own, audit, CLOCK, OM, 6).read(UUID.randomUUID(), UUID.randomUUID(), PIC).categories().get(0).name());
    var none = new AiConfig.MenuAiOverride(new NoAiClient());
    assertEquals("Main", new DefaultMenuReaderService(main, none, audit, CLOCK, OM, 6).read(UUID.randomUUID(), UUID.randomUUID(), PIC).categories().get(0).name());
    assertFalse(new DefaultMenuReaderService(new NoAiClient(), none, audit, CLOCK, OM, 6).available());
  }

  @Test void theOpenAiStyleClientAsksForRoomAndCanSwitchThinkingOff() throws Exception {
    var bodies = new ArrayList<JsonNode>();
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/", ex -> {
      bodies.add(OM.readTree(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
      var out = "{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}".getBytes(StandardCharsets.UTF_8); ex.getResponseHeaders().add("content-type", "application/json"); ex.sendResponseHeaders(200, out.length); ex.getResponseBody().write(out); ex.close();
    });
    server.start();
    try {
      var base = "http://127.0.0.1:" + server.getAddress().getPort(); var http = HttpClient.newHttpClient();
      new OpenAiCompatAiClient(http, OM, base, "k", "m", Duration.ofSeconds(5), "none", 8192).chatWithImage("s", "q", "image/jpeg", "QUJD");
      assertEquals(8192, bodies.get(0).path("max_tokens").asInt()); assertEquals("none", bodies.get(0).path("reasoning_effort").asText());
      new OpenAiCompatAiClient(http, OM, base, "k", "m", Duration.ofSeconds(5)).chatWithImage("s", "q", "image/jpeg", "QUJD");
      assertEquals(4096, bodies.get(1).path("max_tokens").asInt()); assertTrue(bodies.get(1).path("reasoning_effort").isMissingNode());
    } finally { server.stop(0); }
  }

  @Test void aProviderLimitIsExplainedDifferentlyFromABreakdown() throws Exception {
    var t = UUID.randomUUID();
    AiClient limited = new AiClient() {
      @Override public boolean configured() { return true; }
      @Override public Reply chat(String s, List<Turn> x, List<ToolSpec> tools) { throw new Unavailable("no"); }
      @Override public Reply chatWithImage(String s, String q, String type, String b64) { throw new Unavailable("limit", 429); }
    };
    assertEquals("AI_LIMIT", assertThrows(ApiException.class, () -> svc(limited, 6).read(t, t, PIC)).code());
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/", ex -> {
      ex.getRequestBody().readAllBytes(); var out = "{\"error\":{\"code\":429,\"message\":\"secret words\",\"status\":\"RESOURCE_EXHAUSTED\"}}".getBytes(StandardCharsets.UTF_8);
      ex.sendResponseHeaders(429, out.length); ex.getResponseBody().write(out); ex.close();
    });
    server.start();
    try {
      var e = assertThrows(AiClient.Unavailable.class, () -> new OpenAiCompatAiClient(HttpClient.newHttpClient(), OM, "http://127.0.0.1:" + server.getAddress().getPort(), "k", "m", Duration.ofSeconds(5)).chatWithImage("s", "q", "image/jpeg", "QUJD"));
      assertEquals(429, e.status()); assertFalse(e.getMessage().contains("secret words"));
    } finally { server.stop(0); }
  }
}
