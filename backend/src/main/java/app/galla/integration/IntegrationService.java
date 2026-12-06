package app.galla.integration;
import app.galla.integration.IntegrationDtos.*;
import java.util.List;
import java.util.UUID;

public interface IntegrationService {
  List<AccountView> accounts(UUID tenantId, UUID outletId);
  AccountView create(UUID tenantId, UUID userId, AccountIn in);
  AccountView update(UUID tenantId, UUID userId, UUID id, AccountPatch p);
}
