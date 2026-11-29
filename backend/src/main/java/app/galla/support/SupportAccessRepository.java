package app.galla.support;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
public interface SupportAccessRepository {
  record Grant(UUID id, Instant expiresAt, Instant createdAt, String grantedByName) {}
  record TenantGrant(UUID tenantId, String restaurant, Instant expiresAt) {}
  UUID create(UUID tenantId, UUID grantedBy, Instant expiresAt);
  List<Grant> active(UUID tenantId, Instant now);
  /** Tenant-scoped: a restaurant can only end its own grants. */
  boolean revoke(UUID tenantId, UUID grantId, Instant now);
  boolean hasActive(UUID tenantId, Instant now);
  /** One row per restaurant that currently allows support access (latest expiry). */
  List<TenantGrant> tenantsAllowing(Instant now);
}
