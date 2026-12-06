package app.galla.integration;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/** Item mapping ("Mapping needed", plan 27.A.4): which platform item is which Galla item. */
public final class MappingDtos {
  private MappingDtos() {}
  /** MAPPED needs {@code menuItemId} (and optionally a variant); IGNORED, for lines that are not food such as a platform fee, needs neither. */
  public record MappingIn(@NotNull UUID accountId, @NotBlank @Size(max = 120) String externalItemId, @Size(max = 120) String externalVariantId, @Size(max = 200) String externalName,
      @NotNull @Pattern(regexp = "MAPPED|IGNORED") String status, UUID menuItemId, UUID itemVariantId) {}
  public record MappingView(UUID id, UUID accountId, String externalItemId, String externalVariantId, String externalName, String status, UUID menuItemId, String menuItemName, UUID itemVariantId, String variantName) {}
  /** A platform item that appeared on a waiting order and has no mapping yet. */
  public record NeededView(String externalItemId, String externalVariantId, String name, int orders, String firstExternalOrderId) {}
}
