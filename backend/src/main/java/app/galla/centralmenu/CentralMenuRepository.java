package app.galla.centralmenu;
import app.galla.centralmenu.CentralMenuDtos.*;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Storage port for publishing one outlet's menu to others of the same tenant. Every call is tenant-scoped. */
public interface CentralMenuRepository {
  record RunRow(UUID id, UUID sourceOutletId, String mode, java.time.Instant createdAt, String summary) {}
  record ResetInfo(UUID itemId, UUID outletId, UUID sourceOutletId) {}
  Optional<String> outletName(UUID tenant, UUID outlet);
  /** Tells the database triggers that the changes in this transaction come from a publish, not from an outlet editing its own copy. */
  void markPublishing();
  /** Copies the master menu into the target outlet. {@code onlyItem} limits the work to one item (used by "Reset to master"). */
  CentralCounts sync(UUID tenant, UUID source, UUID target, boolean updateExisting, UUID onlyItem);
  void clearOverrides(UUID tenant, UUID item);
  void touchVersion(UUID tenant, UUID outlet);
  UUID insertRun(UUID tenant, UUID source, List<UUID> targets, String mode, UUID user, String summaryJson);
  List<RunRow> runs(UUID tenant, int limit);
  List<CentralOverrideView> overrides(UUID tenant, UUID outlet);
  Optional<ResetInfo> resetInfo(UUID tenant, UUID item);
}
