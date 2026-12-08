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
  public record Paired(UUID deviceId, UUID outletId, String name, String seriesCode, String deviceKey) {}
  public record HeartbeatIn(@Min(0) @Max(1_000_000) int pendingCount, @Min(0) Integer localSeq, @Size(max = 12) String fiscalYear, @Size(max = 40) String appVersion, @NotNull Instant clientTime) {}
  public record HeartbeatOut(Instant serverTime, String status, int clockSkewSeconds) {}
}
