package app.galla.insights;

import java.util.List;

/** Used when AI is off or not set up. */
final class NoAiClient implements AiClient {
  @Override public boolean configured() { return false; }
  @Override public Reply chat(String system, List<Turn> turns, List<ToolSpec> tools) { throw new Unavailable("AI is not set up"); }
}
