package app.galla.starter;
import java.util.List;

public final class StarterDtos {
  private StarterDtos() {}
  public record Size(String name, String price) {}
  public record TemplateItem(String name, String foodType, String description, List<Size> sizes, String price) {}
  public record TemplateCategory(String name, List<TemplateItem> items) {}
  public record Template(String key, String title, String description, String note, List<TemplateCategory> categories) {}

  public record TemplateView(String key, String title, String description, String note, int categories, int items, List<String> categoryNames) {}
  /** {@code skipped} are items that were already on the menu; they are never changed. */
  public record ApplyResult(String key, int categoriesCreated, int itemsCreated, int itemsSkipped) {}
}
