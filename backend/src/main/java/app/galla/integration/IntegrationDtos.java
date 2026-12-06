package app.galla.integration;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

/** Online-order integration accounts (plan 27.A). Secrets go in and never come back out. */
public final class IntegrationDtos {
  private IntegrationDtos() {}
  /** {@code provider} is the adapter code, lower case; no provider name is built into the schema or the code. */
  public record AccountIn(@NotNull UUID outletId,
      @NotBlank @Pattern(regexp = "^[a-z][a-z0-9_]{1,30}$", message = "Use lower-case letters, digits and underscores, 2 to 31 characters") String provider,
      @Pattern(regexp = "AGGREGATOR|MIDDLEWARE") String kind,
      @NotBlank @Size(max = 80) String displayName,
      @NotBlank @Size(max = 80) String externalStoreId,
      @NotBlank @Size(max = 4000) String credentials,
      @Size(min = 1, max = 500) String webhookSecret) {}
  /** Every field is optional; nulls keep the stored value. {@code enabled=false} disables the account. */
  public record AccountPatch(@Size(min = 1, max = 80) String displayName,
      @Size(min = 1, max = 4000) String credentials,
      @Size(min = 1, max = 500) String webhookSecret,
      Boolean autoAccept,
      @Min(30) @Max(3600) Integer acceptSlaSeconds,
      Boolean storeOpen,
      Boolean enabled) {}
  /** There is deliberately no credentials field here. */
  public record AccountView(UUID id, UUID outletId, String provider, String kind, String displayName, String externalStoreId, String status,
      boolean autoAccept, int acceptSlaSeconds, boolean storeOpen, String lastError, Instant lastSyncAt, long version) {}
}
