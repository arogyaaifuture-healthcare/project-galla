package app.galla.offline;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.offline.DeviceDtos.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultDeviceService implements DeviceService {
  static final Duration PAIRING_VALID = Duration.ofMinutes(30), ONLINE_WITHIN = Duration.ofMinutes(3);
  private static final String KEY_PREFIX = "galla_dev_";
  /** No 0/O/1/I: a code read out loud or typed from a screen is not mistaken. 10 characters of 32 is 50 bits. */
  private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  private final DeviceRepository repo; private final SyncRepository sync; private final AuditLog audit; private final Clock clock; private final int safetySkip; private final SecureRandom random = new SecureRandom();
  DefaultDeviceService(DeviceRepository repo, SyncRepository sync, AuditLog audit, Clock clock, @org.springframework.beans.factory.annotation.Value("${galla.offline.safety-skip:10}") int safetySkip) {
    this.repo = repo; this.sync = sync; this.audit = audit; this.clock = clock; this.safetySkip = Math.max(1, safetySkip);
  }

  static String hash(String secret) {
    try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8))); }
    catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
  }
  /** "abcde-fghjk" and " ABCDEFGHJK " are the same code. */
  static String clean(String code) { return code.replaceAll("[\\s-]", "").toUpperCase(java.util.Locale.ROOT); }
  private String newCode() { var sb = new StringBuilder(10); for (int i = 0; i < 10; i++) sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length()))); return sb.toString(); }
  private static String shown(String code) { return code.substring(0, 5) + "-" + code.substring(5); }
  private Instant onlineSince() { return clock.instant().minus(ONLINE_WITHIN); }
  private static ApiException notPaired() { return new ApiException(HttpStatus.FORBIDDEN, "DEVICE_NOT_PAIRED", "This terminal is not paired. Pair it in Settings with a code from the owner."); }

  @Override public List<DeviceView> list(UUID t, UUID outlet) {
    if (repo.offlineEnabled(t, outlet).isEmpty()) throw ApiException.notFound("Outlet");
    return repo.list(t, outlet, onlineSince());
  }
  @Override @Transactional public DeviceCreated create(UUID t, UUID user, DeviceIn in) {
    if (!repo.offlineEnabled(t, in.outletId()).orElseThrow(() -> ApiException.notFound("Outlet"))) throw ApiException.conflict("OFFLINE_DISABLED", "Offline billing is switched off for this outlet");
    var code = newCode(); var expires = clock.instant().plus(PAIRING_VALID); UUID id;
    try { id = repo.insert(t, in.outletId(), in.name(), in.seriesCode(), hash(code), expires, user); }
    catch (DuplicateKeyException e) { throw ApiException.conflict("SERIES_TAKEN", "Series " + in.seriesCode() + " is already used by another terminal here. A series is never reused, even after a terminal is switched off."); }
    audit.record(AuditEvent.tenantUser(t, user, "DEVICE_CREATED", "device", id, Map.of("name", in.name().trim(), "series", in.seriesCode())));
    return new DeviceCreated(id, in.name().trim(), in.seriesCode(), shown(code), expires);
  }
  @Override @Transactional public PairingCode newPairingCode(UUID t, UUID user, UUID id) {
    var code = newCode(); var expires = clock.instant().plus(PAIRING_VALID);
    if (!repo.setPairingCode(t, id, hash(code), expires)) { repo.get(t, id, onlineSince()).orElseThrow(() -> ApiException.notFound("Terminal")); throw ApiException.conflict("DEVICE_REVOKED", "This terminal was switched off. Add a new terminal instead."); }
    audit.record(AuditEvent.tenantUser(t, user, "DEVICE_PAIRING_CODE_CREATED", "device", id, Map.of()));
    return new PairingCode(shown(code), expires);
  }
  @Override @Transactional public DeviceView revoke(UUID t, UUID user, UUID id) {
    if (!repo.revoke(t, id, user, clock.instant())) { repo.get(t, id, onlineSince()).orElseThrow(() -> ApiException.notFound("Terminal")); throw ApiException.conflict("DEVICE_REVOKED", "This terminal is already switched off"); }
    audit.record(AuditEvent.tenantUser(t, user, "DEVICE_REVOKED", "device", id, Map.of()));
    return repo.get(t, id, onlineSince()).orElseThrow();
  }
  @Override @Transactional public Paired pair(String pairingCode, String userAgent) {
    var bytes = new byte[32]; random.nextBytes(bytes);
    var key = KEY_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    var d = repo.pair(hash(clean(pairingCode)), clock.instant(), hash(key), userAgent == null ? "" : userAgent)
        .orElseThrow(() -> new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PAIRING_CODE_INVALID", "That code is not correct, was already used, or has expired. Ask the owner for a new one."));
    // paired before = browser data lost (or a deliberate re-pairing): continue each year's numbers past anything that may already be printed
    var resume = d.registrationCount() > 1 ? sync.resumeAfterStorageLoss(d.tenantId(), d.outletId(), d.id(), d.seriesCode(), safetySkip) : List.<Resume>of();
    audit.record(AuditEvent.system(d.tenantId(), d.registrationCount() > 1 ? "DEVICE_REPAIRED" : "DEVICE_PAIRED", "device", d.id(), Map.of("name", d.name(), "series", d.seriesCode(), "resumed", resume.size())));
    boolean again = d.registrationCount() > 1;
    return new Paired(d.id(), d.outletId(), d.name(), d.seriesCode(), key, resume, again ? sync.lastDeviceSeq(d.id()) : 0, again ? sync.dayNumbers(d.id()) : List.<DayNumbers>of());
  }
  @Override @Transactional public HeartbeatOut heartbeat(UUID tenant, String deviceKey, HeartbeatIn in) {
    if (deviceKey == null || !deviceKey.startsWith(KEY_PREFIX) || deviceKey.length() > 100) throw notPaired();
    var d = repo.byKeyHash(hash(deviceKey)).filter(x -> x.tenantId().equals(tenant)).orElseThrow(DefaultDeviceService::notPaired);
    if ("REVOKED".equals(d.status())) throw new ApiException(HttpStatus.FORBIDDEN, "DEVICE_REVOKED", "This terminal was switched off by the owner.");
    var now = clock.instant(); long skew = Duration.between(now, in.clientTime()).getSeconds();
    int clamped = (int) Math.max(-86_400L * 365, Math.min(86_400L * 365, skew));
    repo.heartbeat(d.id(), now, in.pendingCount(), in.localSeq(), in.fiscalYear(), in.appVersion(), clamped);
    return new HeartbeatOut(now, d.status(), clamped, sync.inactiveUserIds(tenant));
  }

  @Override public OfflineSettings settings(UUID t, UUID outlet) { return repo.offlineSettings(t, outlet).orElseThrow(() -> ApiException.notFound("Outlet")); }
  @Override @Transactional public OfflineSettings updateSettings(UUID t, UUID user, UUID outlet, OfflineSettingsIn in) {
    if (!repo.updateOfflineSettings(t, outlet, in.offlineEnabled(), in.offlineMaxHours())) throw ApiException.notFound("Outlet");
    audit.record(AuditEvent.tenantUser(t, user, "OFFLINE_SETTINGS_CHANGED", "outlet", outlet, Map.of("enabled", in.offlineEnabled(), "maxHours", in.offlineMaxHours())));
    return new OfflineSettings(in.offlineEnabled(), in.offlineMaxHours());
  }
}
