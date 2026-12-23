package app.galla.insights;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;
public final class MenuReaderDtos {
  private MenuReaderDtos() {}
  /** The picture is a base64 string without the data: prefix, already shrunk by the browser. */
  public record MenuReadIn(@NotBlank @Pattern(regexp = "image/(jpeg|png|webp)") String mediaType, @NotBlank @Size(max = 4_000_000) String imageBase64) {}
  public record MenuDraftItem(String name, BigDecimal price, String foodType) {}
  public record MenuDraftCategory(String name, List<MenuDraftItem> items) {}
  /** A draft for the owner to review. Nothing is saved until the owner confirms it. */
  public record MenuDraft(List<MenuDraftCategory> categories, int itemCount) {}
}
