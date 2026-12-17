package app.galla.centralmenu;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

public final class CentralMenuDtos {
  private CentralMenuDtos() {}
  /** {@code mode} is ADD_AND_UPDATE (default) or ADD_ONLY. */
  public record CentralPublishIn(@NotNull UUID sourceOutletId, @NotEmpty @Size(max = 20) List<UUID> targetOutletIds, @Pattern(regexp = "ADD_AND_UPDATE|ADD_ONLY") String mode) {}
  public record CentralCounts(int categoriesCreated, int itemsCreated, int itemsUpdated, int skippedOverridden, int skippedNameExists, int itemsDeactivated, int variantsChanged, int groupsChanged) {}
  public record CentralTargetResult(UUID outletId, String outletName, CentralCounts counts) {}
  public record CentralPublishResult(boolean dryRun, String mode, List<CentralTargetResult> targets, UUID runId) {}
  public record CentralRunView(UUID id, UUID sourceOutletId, String mode, String createdAt, List<CentralTargetResult> targets) {}
  public record CentralOverrideView(UUID itemId, String name, UUID sourceItemId, List<String> fields) {}
}
