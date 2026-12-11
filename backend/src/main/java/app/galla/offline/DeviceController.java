package app.galla.offline;
import app.galla.offline.DeviceDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.AllowedWhenInactive;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Terminals that may keep billing without internet. Owner adds and switches them off; owner and manager can see them. */
@RestController @RequestMapping("/api/v1")
public class DeviceController {
  private final DeviceService devices; private final PairRateLimit limit;
  DeviceController(DeviceService devices, PairRateLimit limit) { this.devices = devices; this.limit = limit; }

  @PreAuthorize("hasAnyRole('OWNER','MANAGER')") @GetMapping("/devices")
  List<DeviceView> list(@RequestParam UUID outletId) { return devices.list(CurrentUser.get().tenantId(), outletId); }
  @RequiresActiveSubscription @PreAuthorize("hasRole('OWNER')") @PostMapping("/devices") @ResponseStatus(HttpStatus.CREATED)
  DeviceCreated create(@Valid @RequestBody DeviceIn in) { var c = CurrentUser.get(); return devices.create(c.tenantId(), c.userId(), in); }
  @RequiresActiveSubscription @PreAuthorize("hasRole('OWNER')") @PostMapping("/devices/{id}/pairing-code")
  PairingCode pairingCode(@PathVariable UUID id) { var c = CurrentUser.get(); return devices.newPairingCode(c.tenantId(), c.userId(), id); }
  @RequiresActiveSubscription @PreAuthorize("hasRole('OWNER')") @PostMapping("/devices/{id}/revoke")
  DeviceView revoke(@PathVariable UUID id) { var c = CurrentUser.get(); return devices.revoke(c.tenantId(), c.userId(), id); }

  /** Public: no one is signed in on a terminal that is being paired; the one-time code is the proof. */
  @AllowedWhenInactive @PostMapping("/devices/pair")
  Paired pair(@Valid @RequestBody PairIn in, @RequestHeader(value = "User-Agent", required = false) String userAgent, jakarta.servlet.http.HttpServletRequest req) {
    var who = caller(req); limit.check(who);
    try { return devices.pair(in.pairingCode(), userAgent); }
    catch (app.galla.common.ApiException e) { if ("PAIRING_CODE_INVALID".equals(e.code())) limit.failed(who); throw e; }
  }
  private static String caller(jakarta.servlet.http.HttpServletRequest r) {
    var cf = r.getHeader("CF-Connecting-IP"); if (cf != null && !cf.isBlank()) return cf.trim();
    var xff = r.getHeader("X-Forwarded-For"); if (xff != null && !xff.isBlank()) return xff.split(",")[0].trim();
    return r.getRemoteAddr();
  }

  @PreAuthorize("hasAnyRole('OWNER','MANAGER')") @GetMapping("/outlets/{id}/offline-settings")
  OfflineSettings settings(@PathVariable UUID id) { return devices.settings(CurrentUser.get().tenantId(), id); }
  @RequiresActiveSubscription @PreAuthorize("hasRole('OWNER')") @PutMapping("/outlets/{id}/offline-settings")
  OfflineSettings updateSettings(@PathVariable UUID id, @Valid @RequestBody OfflineSettingsIn in) { var c = CurrentUser.get(); return devices.updateSettings(c.tenantId(), c.userId(), id, in); }

  /** A signed-in user on a paired terminal says how it is doing (every minute while online). */
  @AllowedWhenInactive @PostMapping("/sync/heartbeat")
  HeartbeatOut heartbeat(@RequestHeader(value = "X-Device-Key", required = false) String key, @Valid @RequestBody HeartbeatIn in) { return devices.heartbeat(CurrentUser.get().tenantId(), key, in); }
}
