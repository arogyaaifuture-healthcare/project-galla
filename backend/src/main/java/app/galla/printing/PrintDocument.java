package app.galla.printing;
import java.util.List;

/** What gets printed, as plain blocks. One document feeds both renderers (browser HTML and ESC/POS bytes), so the two layouts can never drift apart. */
public record PrintDocument(String type, int columns, List<Block> blocks) {
  public enum Align { LEFT, CENTER, RIGHT }
  public sealed interface Block permits Text, Rule, Feed, Qr, Cut {}
  /** One printed line. The text is already laid out to fit {@code columns}; align only matters for lines shorter than the paper. */
  public record Text(String text, Align align, boolean bold, boolean big) implements Block {}
  public record Rule() implements Block {}
  public record Feed(int lines) implements Block {}
  public record Qr(String data) implements Block {}
  public record Cut() implements Block {}
}
