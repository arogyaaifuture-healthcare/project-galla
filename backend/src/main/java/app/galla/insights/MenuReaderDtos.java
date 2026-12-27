package app.galla.insights;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;
public final class MenuReaderDtos {
  private MenuReaderDtos() {}
  /** The picture is a base64 string without the data: prefix, already shrunk by the browser. */
  public record MenuReadIn(@NotBlank @Pattern(regexp = "image/(jpeg|png|webp)") String mediaType, @NotBlank @Size(max = 4_000_000) String imageBase64) {}
  /** description is the line the menu prints about the dish (ingredients, sauce, how it is made), copied as printed, or null when the menu prints none. check is true when the reader was unsure of the name or the price (blurry, cut off), so the owner looks at that line first. */
  public record MenuDraftItem(String name, BigDecimal price, String foodType, boolean check, String description) {
    public MenuDraftItem(String name, BigDecimal price, String foodType, boolean check) { this(name, price, foodType, check, null); }
    public MenuDraftItem(String name, BigDecimal price, String foodType) { this(name, price, foodType, false, null); }
  }
  public record MenuDraftCategory(String name, List<MenuDraftItem> items) {}
  /** A draft for the owner to review. Nothing is saved until the owner confirms it. */
  public record MenuDraft(List<MenuDraftCategory> categories, int itemCount) {}
}
