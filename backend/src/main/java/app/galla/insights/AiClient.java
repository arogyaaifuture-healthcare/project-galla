package app.galla.insights;

import java.util.List;
import java.util.Map;

/** The only thing Ask Galla needs from an AI provider: one chat step with tools. Providers are swapped behind this. */
public interface AiClient {
  /** False when AI is switched off or not set up; the quick questions still work. */
  boolean configured();
  Reply chat(String system, List<Turn> turns, List<ToolSpec> tools);
  /** One question about one picture (base64, no data: prefix). Providers that cannot read images keep this default. */
  default Reply chatWithImage(String system, String text, String mediaType, String base64) { throw new Unavailable("This AI provider cannot read images"); }

  record ToolSpec(String name, String description, Map<String, Object> schema) {}
  record ToolCall(String id, String name, Map<String, Object> args) {}
  record ToolResult(String callId, String content) {}
  /** role is user, assistant or tool. */
  record Turn(String role, String text, List<ToolCall> calls, List<ToolResult> results) {
    public static Turn user(String text) { return new Turn("user", text, List.of(), List.of()); }
    public static Turn assistant(String text, List<ToolCall> calls) { return new Turn("assistant", text, calls, List.of()); }
    public static Turn tool(List<ToolResult> results) { return new Turn("tool", "", List.of(), results); }
  }
  record Reply(String text, List<ToolCall> calls, int inputTokens, int outputTokens) {}

  /** The provider could not answer (down, slow, refused). The message is safe to log and never holds the key. */
  class Unavailable extends RuntimeException {
    private final int status; private final String reason;
    public Unavailable(String message) { this(message, 0); }
    /** status is the provider's HTTP status, or 0 when there was none (network trouble). */
    public Unavailable(String message, int status) { this(message, status, ""); }
    /** reason is a short, safe label for the person to read out (for example "404 NOT_FOUND" or "timed out"): never the provider's message, a URL or a key. */
    public Unavailable(String message, int status, String reason) { super(message); this.status = status; this.reason = reason == null || !reason.matches("[A-Za-z0-9_ ]{1,60}") ? "" : reason; }
    public int status() { return status; }
    public String reason() { return reason; }
  }
}
