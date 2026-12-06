package app.galla.integration;
import app.galla.integration.MappingDtos.*;
import java.util.List;
import java.util.UUID;

public interface MappingService {
  List<MappingView> mappings(UUID tenantId, UUID accountId);
  List<NeededView> needed(UUID tenantId, UUID accountId);
  /** Creates or changes the mapping for one platform item; waiting orders are checked again. */
  MappingView save(UUID tenantId, UUID userId, MappingIn in);
  void delete(UUID tenantId, UUID userId, UUID id);
}
