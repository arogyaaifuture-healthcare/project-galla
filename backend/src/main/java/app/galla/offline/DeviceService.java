package app.galla.offline;
import app.galla.offline.DeviceDtos.*;
import java.util.List;
import java.util.UUID;

/** Registered billing terminals: add one, pair it with a one-time code, watch it, and switch it off when it is lost. */
public interface DeviceService {
  List<DeviceView> list(UUID tenant, UUID outlet);
  DeviceCreated create(UUID tenant, UUID user, DeviceIn in);
  PairingCode newPairingCode(UUID tenant, UUID user, UUID id);
  DeviceView revoke(UUID tenant, UUID user, UUID id);
  /** Public: the one-time code is the only proof. */
  Paired pair(String pairingCode, String userAgent);
  /** A signed-in user on a paired terminal reports how it is doing. */
  HeartbeatOut heartbeat(UUID tenant, String deviceKey, HeartbeatIn in);
  OfflineSettings settings(UUID tenant, UUID outlet);
  OfflineSettings updateSettings(UUID tenant, UUID user, UUID outlet, OfflineSettingsIn in);
}
