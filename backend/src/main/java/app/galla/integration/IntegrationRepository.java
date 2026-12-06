package app.galla.integration;
import app.galla.integration.IntegrationDtos.AccountView;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Port for integration accounts. Credentials are passed in already encrypted. */
interface IntegrationRepository {
  boolean outletBelongsToTenant(UUID tenantId, UUID outletId);
  UUID insert(UUID tenantId, UUID outletId, String provider, String kind, String displayName, String externalStoreId, String credentialsEncrypted, String webhookSecretEncrypted);
  List<AccountView> list(UUID tenantId, UUID outletId);
  Optional<AccountView> find(UUID tenantId, UUID id);
  /** Nulls keep the stored value; {@code resetError} clears the last error. */
  void update(UUID tenantId, UUID id, String displayName, String credentialsEncrypted, String webhookSecretEncrypted, Boolean autoAccept, Integer acceptSlaSeconds, Boolean storeOpen, String status, boolean resetError);
}
