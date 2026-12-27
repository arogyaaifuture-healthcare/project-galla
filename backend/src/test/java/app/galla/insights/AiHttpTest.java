package app.galla.insights;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** A slow AI answer is reported once and not waited for twice, so the person gets a clear message before the internet side gives up. */
class AiHttpTest {
  @Test void aSlowAnswerIsNotRetried() throws Exception {
    var hits = new AtomicInteger();
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/", ex -> { hits.incrementAndGet(); try { Thread.sleep(3000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } ex.sendResponseHeaders(200, -1); ex.close(); });
    server.start();
    try {
      var base = "http://127.0.0.1:" + server.getAddress().getPort();
      var client = new OpenAiCompatAiClient(HttpClient.newHttpClient(), new ObjectMapper(), base, "k", "m", Duration.ofSeconds(1));
      var e = assertThrows(AiClient.Unavailable.class, () -> client.chatWithImage("s", "q", "image/jpeg", "QUJD"));
      assertTrue(e.getMessage().contains("too long"));
      assertEquals(1, hits.get());
    } finally { server.stop(0); }
  }
}
