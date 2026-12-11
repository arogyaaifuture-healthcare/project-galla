package app.galla.offline;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.UUID;

public final class DeviceDtos {
  private DeviceDtos() {}
  /**
   * The series code is ONE letter, A to Z without B (B is the server's own series). A bill number is series-2026-27-000041, and GST rule 46
   * allows at most 16 characters: one letter already makes exactly 16, so a longer code would make every bill number illegal.
   */
  public record DeviceIn(@NotNull UUID outletId, @NotBlank @Size(max = 40) String name, @NotBlank @Pattern(regexp = "^[AC-Z]$", message = "Use one capital letter from A to Z, not B") String seriesCode) {}
  /** The pairing code is shown once, here; only its hash is stored. */
  public record DeviceCreated(UUID id, String name, String seriesCode, String pairingCode, Instant pairingExpiresAt) {}
  public record PairingCode(String pairingCode, Instant pairingExpiresAt) {}
  public record DeviceView(UUID id, UUID outletId, String name, String seriesCode, String status, Instant pairedAt, int timesPaired, Instant lastSeenAt, boolean online,
      int pendingCount, Integer lastReportedSeq, String lastReportedFiscalYear, Integer clockSkewSeconds, String appVersion, Instant pairingExpiresAt) {}
  public record PairIn(@NotBlank @Size(max = 40) String pairingCode) {}
  /** The device key is shown once, here; only its hash is stored. */
  /** `resume` is empty on a first pairing. After a re-pairing it says where each fiscal year's bill numbers continue, so a number a customer may already hold is never used twice. */
  public record Resume(String fiscalYear, int seq) {}
/** The highest order and kitchen-ticket number Galla already holds for a day, so a re-paired counter never reuses one. */
  public record DayNumbers(java.time.LocalDate businessDate, int orderNo, int kotNo) {}
  /** After a re-pairing, `syncSeq` is the last send number Galla has seen from this counter and `days` the last 7 days of order/ticket numbers; both are empty/0 on a first pairing. */
  public record Paired(UUID deviceId, UUID outletId, String name, String seriesCode, String deviceKey, java.util.List<Resume> resume, long syncSeq, java.util.List<DayNumbers> days) {}
  public record OfflineSettings(boolean offlineEnabled, int offlineMaxHours) {}
  public record OfflineSettingsIn(boolean offlineEnabled, @Min(1) @Max(720) int offlineMaxHours) {}
  public record HeartbeatIn(@Min(0) @Max(1_000_000) int pendingCount, @Min(0) Integer localSeq, @Size(max = 12) String fiscalYear, @Size(max = 40) String appVersion, @NotNull Instant clientTime) {}
  /** `disabledUserIds` are people who may no longer sign in; a terminal drops their quick PIN. */
  public record HeartbeatOut(Instant serverTime, String status, int clockSkewSeconds, java.util.List<UUID> disabledUserIds) {}
}
