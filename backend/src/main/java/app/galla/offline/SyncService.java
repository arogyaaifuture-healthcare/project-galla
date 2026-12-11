package app.galla.offline;
import app.galla.offline.SyncDtos.*;
import java.util.List;
import java.util.UUID;

/** Takes in what counters did while offline: applies it once, however many times it is sent, and flags what a person should look at. */
public interface SyncService {
  PushOut push(UUID tenant, UUID user, String deviceKey, PushIn in);
  List<ConflictView> conflicts(UUID tenant, UUID outlet, String status);
  void resolveConflict(UUID tenant, UUID user, UUID id, String note);
  List<CommandView> commands(UUID tenant, UUID outlet, String status);
  /** Owner: tries a rejected command again after the cause was fixed. The payload was kept, so nothing is lost. */
  CommandResult retry(UUID tenant, UUID user, UUID id);
  List<GapView> gaps(UUID tenant, UUID outlet, String status);
  void explainGap(UUID tenant, UUID user, UUID id, String explanation);
  PushOut finalSync(UUID tenant, UUID user, UUID deviceId, FinalIn in);
}
