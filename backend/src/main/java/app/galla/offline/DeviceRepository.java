package app.galla.offline;
import app.galla.offline.DeviceDtos.DeviceView;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Port for registered terminals. */
public interface DeviceRepository {
  record Ref(UUID id, UUID tenantId, UUID outletId, String status, String name, String seriesCode, int registrationCount) {}
  Optional<Boolean> offlineEnabled(UUID tenant, UUID outlet);
  /** Throws {@link org.springframework.dao.DuplicateKeyException} when the series code is already used in the outlet (also by a revoked terminal). */
  UUID insert(UUID tenant, UUID outlet, String name, String seriesCode, String pairingHash, Instant pairingExpires, UUID createdBy);
  List<DeviceView> list(UUID tenant, UUID outlet, Instant onlineSince);
  Optional<DeviceView> get(UUID tenant, UUID id, Instant onlineSince);
  /** Gives a not-revoked terminal a fresh one-time code. */
  boolean setPairingCode(UUID tenant, UUID id, String pairingHash, Instant expires);
  /** Marks the terminal paired when the code is right and unused; the code stops working. */
  Optional<Ref> pair(String pairingHash, Instant now, String keyHash, String userAgent);
  boolean revoke(UUID tenant, UUID id, UUID by, Instant now);
  Optional<Ref> byKeyHash(String keyHash);
  Optional<Ref> byId(UUID tenant, UUID id);
  void heartbeat(UUID id, Instant now, int pendingCount, Integer localSeq, String fiscalYear, String appVersion, int skewSeconds);

  Optional<Instant> revokedAt(UUID tenant, UUID id);
  Optional<app.galla.offline.DeviceDtos.OfflineSettings> offlineSettings(UUID tenant, UUID outlet);
  boolean updateOfflineSettings(UUID tenant, UUID outlet, boolean enabled, int maxHours);
}
