package app.galla.insights;

import static org.junit.jupiter.api.Assertions.*;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.insights.MenuReaderDtos.MenuReadIn;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Photo to menu: a printed description is copied when there is one and left empty otherwise; a failure says why, safely. */
class MenuReaderDescriptionTest {
  static final ObjectMapper OM = new ObjectMapper();
  static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-27T04:00:00Z"), ZoneOffset.UTC);
  static final AuditLog AUDIT = new AuditLog() {
    @Override public void record(AuditEvent e) { }
    @Override public List<Map<String, Object>> recent(UUID t, int limit, String action) { return List.of(); }
  };
  static final MenuReadIn PIC = new MenuReadIn("image/jpeg", "AAAA");
  final UUID t = UUID.randomUUID();
  static AiClient fake(String text) {
    return new AiClient() {
      @Override public boolean configured() { return true; }
      @Override public Reply chat(String s, List<Turn> turns, List<ToolSpec> tools) { throw new Unavailable("no"); }
      @Override public Reply chatWithImage(String s, String q, String type, String b64) { return new Reply(text, List.of(), 1, 1); }
    };
  }
  static AiClient failing(AiClient.Unavailable e) {
    return new AiClient() {
      @Override public boolean configured() { return true; }
      @Override public Reply chat(String s, List<Turn> turns, List<ToolSpec> tools) { throw e; }
      @Override public Reply chatWithImage(String s, String q, String type, String b64) { throw e; }
    };
  }
  DefaultMenuReaderService svc(AiClient ai) { return new DefaultMenuReaderService(ai, AUDIT, CLOCK, OM, 10); }

  @Test void aPrintedDescriptionIsKeptAndAMissingOneStaysEmpty() {
    var text = "{\"categories\":[{\"name\":\"Pasta\",\"items\":["
        + "{\"name\":\"White Sauce Pasta\",\"price\":220,\"veg\":true,\"check\":false,\"description\":\"Penne in creamy white sauce with mushrooms\"},"
        + "{\"name\":\"Dal\",\"price\":150,\"veg\":null,\"check\":false,\"description\":null},"
        + "{\"name\":\"Raita\",\"price\":60,\"description\":\"   \"},"
        + "{\"name\":\"Soup\",\"price\":90,\"description\":12}]}]}";
    var items = svc(fake(text)).read(t, t, PIC).categories().get(0).items();
    assertEquals("Penne in creamy white sauce with mushrooms", items.get(0).description());
    assertNull(items.get(1).description()); assertNull(items.get(2).description()); assertNull(items.get(3).description());
  }

  @Test void aVeryLongDescriptionIsCutShort() {
    var text = "{\"categories\":[{\"name\":\"A\",\"items\":[{\"name\":\"X\",\"price\":10,\"description\":\"" + "a".repeat(500) + "\"}]}]}";
    assertEquals(200, svc(fake(text)).read(t, t, PIC).categories().get(0).items().get(0).description().length());
  }

  @Test void aFailureNamesTheReasonButNeverMoreThanAShortSafeLabel() {
    var e = assertThrows(ApiException.class, () -> svc(failing(new AiClient.Unavailable("x", 404, "404 NOT_FOUND"))).read(t, t, PIC));
    assertTrue(e.getMessage().endsWith("(Reason: 404 NOT_FOUND)"));
    var odd = assertThrows(ApiException.class, () -> svc(failing(new AiClient.Unavailable("x", 500, "key=abc&secret"))).read(t, t, PIC));
    assertFalse(odd.getMessage().contains("Reason"));
    var none = assertThrows(ApiException.class, () -> svc(failing(new AiClient.Unavailable("x"))).read(t, t, PIC));
    assertFalse(none.getMessage().contains("Reason"));
  }
}
