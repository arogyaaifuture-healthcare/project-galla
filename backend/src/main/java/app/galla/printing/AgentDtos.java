package app.galla.printing;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.UUID;

public final class AgentDtos {
  private AgentDtos() {}
  public record AgentIn(@NotNull UUID outletId, @NotBlank @Size(max = 60) String name) {}
  public record AgentPatch(Boolean active) {}
  /** The token is shown once, here; only its hash is stored. */
  public record AgentCreated(UUID id, String name, String token) {}
  public record AgentView(UUID id, UUID outletId, String name, boolean active, Instant lastSeenAt, boolean online) {}
  /** What an agent receives: raw ESC/POS bytes (base64) and where to send them. */
  public record AgentJob(UUID jobId, UUID printerId, String address, String payload, int attempt) {}
  public record JobResult(@NotNull Boolean ok, @Size(max = 300) String error) {}
  public record JobView(UUID id, UUID printerId, String printer, String docType, String status, int attempts, String lastError, Instant createdAt, Instant printedAt) {}
}
