package app.galla.menutimes;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.UUID;

public final class MenuTimeDtos {
  private MenuTimeDtos() {}
  private static final String TIME = "^([01]\\d|2[0-3]):[0-5]\\d$";

  /** Create and replace use the same body; the outlet comes from the request. */
  public record MenuTimeBody(@NotBlank @Size(max = 60) String name, @NotEmpty @Size(max = 7) List<@NotNull @Min(1) @Max(7) Integer> weekdays,
      @NotNull @Pattern(regexp = TIME, message = "Use a time like 07:00") String startTime, @NotNull @Pattern(regexp = TIME, message = "Use a time like 11:30") String endTime,
      @NotEmpty @Size(max = 100) List<@NotNull UUID> categoryIds, Boolean active) {}
  public record MenuTimeView(UUID id, String name, List<Integer> weekdays, String startTime, String endTime, List<UUID> categoryIds, List<String> categoryNames, boolean active, boolean activeNow) {}
  /** What the order screen needs to know about one category right now. {@code servedDuring} is null for a category that is served all day. */
  public record CategoryTiming(boolean servedNow, String servedDuring) {}
}
