package app.galla.insights;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Shapes for Ask Galla. Rows are plain tables (column name to text), exactly what the tools returned. */
public final class InsightsDtos {
  private InsightsDtos() {}
  public record Quick(String id, String label) {}
  public record Status(boolean aiReady, int askedToday, int dailyLimit, List<Quick> quick) {}
  /** One report that was run to answer, so the screen can always show how the answer was worked out. */
  public record Step(String tool, String title, List<Map<String, Object>> rows) {}
  public record Answer(boolean ai, String text, List<Step> steps, String note) {}
  public record AskIn(@NotNull UUID outletId, @NotBlank @Size(max = 400) String question) {}
}
