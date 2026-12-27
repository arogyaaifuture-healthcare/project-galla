package app.galla.insights;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;
public final class StockReaderDtos {
  private StockReaderDtos() {}
  /** The picture is a base64 string without the data: prefix, already shrunk by the browser. */
  public record StockReadIn(@NotBlank @Pattern(regexp = "image/(jpeg|png|webp)") String mediaType, @NotBlank @Size(max = 4_000_000) String imageBase64) {}
  /** One line copied from the paper. unitPrice is the printed price for one unit, or null when the paper shows none. check is true when the reader was unsure of the line. */
  public record StockDraftLine(String name, BigDecimal quantity, String unit, BigDecimal unitPrice, boolean check) {}
  /** A draft for the owner to review. Nothing is saved until the owner confirms it. */
  public record StockDraft(List<StockDraftLine> lines, int lineCount) {}
}
