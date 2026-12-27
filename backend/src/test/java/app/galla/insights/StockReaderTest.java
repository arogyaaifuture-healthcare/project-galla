package app.galla.insights;

import static org.junit.jupiter.api.Assertions.*;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.insights.StockReaderDtos.StockReadIn;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Photo to stock: the model's answer is parsed strictly and use is limited. Nothing is guessed. */
class StockReaderTest {
  static final ObjectMapper OM = new ObjectMapper();
  static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-27T04:00:00Z"), ZoneOffset.UTC);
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
  static AiClient failing(int status) {
    return new AiClient() {
      @Override public boolean configured() { return true; }
      @Override public Reply chat(String s, List<Turn> t, List<ToolSpec> tools) { throw new Unavailable("no"); }
      @Override public Reply chatWithImage(String s, String q, String type, String b64) { throw new Unavailable("down", status); }
    };
  }
  DefaultStockReaderService svc(AiClient ai, int perHour) { return new DefaultStockReaderService(ai, audit, CLOCK, OM, perHour); }
  static final StockReadIn PIC = new StockReadIn("image/jpeg", "AAAA");
  final UUID tenant = UUID.randomUUID(), user = UUID.randomUUID();

  @Test void onlyWellFormedLinesWithRealQuantitiesSurvive() {
    var text = "Sure: {\"lines\":[{\"name\":\"Paneer\",\"quantity\":\"5\",\"unit\":\"Kgs.\",\"unitPrice\":320},{\"name\":\"Eggs\",\"quantity\":2,\"unit\":\"crate\",\"unitPrice\":null},"
        + "{\"name\":\"Oil\",\"quantity\":0,\"unit\":\"l\"},{\"name\":\"\",\"quantity\":3,\"unit\":\"kg\"},{\"name\":\"Salt\",\"quantity\":-4,\"unit\":\"kg\"},"
        + "{\"name\":\"Rice\",\"quantity\":10,\"unit\":\"quintal\"},{\"name\":\"Milk\",\"quantity\":12,\"unit\":\"\"},{\"name\":\"Gold\",\"quantity\":99999999,\"unit\":\"kg\"}]}";
    var d = svc(fake(text), 10).parse(text);
    assertEquals(4, d.lineCount());
    var paneer = d.lines().get(0);
    assertEquals("kg", paneer.unit()); assertEquals(0, paneer.quantity().compareTo(java.math.BigDecimal.valueOf(5))); assertEquals(0, paneer.unitPrice().compareTo(java.math.BigDecimal.valueOf(320)));
    assertFalse(paneer.check());
    assertNull(d.lines().get(1).unitPrice());
    var rice = d.lines().get(2);
    assertEquals("", rice.unit()); assertTrue(rice.check());
    var milk = d.lines().get(3);
    assertEquals("", milk.unit()); assertFalse(milk.check());
  }

  @Test void aWholeNumberIsNotWrittenInScientificForm() {
    var d = svc(fake(""), 10).parse("{\"lines\":[{\"name\":\"Flour\",\"quantity\":100,\"unit\":\"kg\"}]}");
    assertEquals("100", d.lines().get(0).quantity().toPlainString());
    try { assertTrue(OM.writeValueAsString(d).contains("\"quantity\":100,")); } catch (com.fasterxml.jackson.core.JsonProcessingException e) { fail(e); }
  }

  @Test void somethingThatIsNotJsonIsExplained() {
    var e = assertThrows(ApiException.class, () -> svc(fake("sorry"), 10).read(tenant, user, PIC));
    assertEquals("STOCK_NOT_READ", e.code());
  }

  @Test void useIsLimitedPerHourAndRecorded() {
    var s = svc(fake("{\"lines\":[{\"name\":\"Paneer\",\"quantity\":5,\"unit\":\"kg\"}]}"), 2);
    s.read(tenant, user, PIC); s.read(tenant, user, PIC);
    assertEquals(2, events.size()); assertEquals("STOCK_PHOTO_READ", events.get(0).action());
    assertEquals("STOCK_PHOTO_LIMIT", assertThrows(ApiException.class, () -> s.read(tenant, user, PIC)).code());
    s.read(UUID.randomUUID(), user, PIC);
  }

  @Test void aProviderLimitIsExplainedDifferentlyFromABreakdown() {
    assertEquals("AI_LIMIT", assertThrows(ApiException.class, () -> svc(failing(429), 10).read(tenant, user, PIC)).code());
    assertEquals("AI_UNAVAILABLE", assertThrows(ApiException.class, () -> svc(failing(500), 10).read(tenant, user, PIC)).code());
  }
}
