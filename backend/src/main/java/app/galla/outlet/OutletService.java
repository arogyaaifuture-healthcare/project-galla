package app.galla.outlet;
import app.galla.outlet.OutletSettings.*;
import java.util.UUID;
public interface OutletService {
  /** Owner adds another outlet; checks the plan limit. */
  View create(UUID tenantId, UUID userId, NewOutlet in);
  View get(UUID tenantId, UUID id);
  View update(UUID tenantId, UUID userId, UUID id, Patch patch);
}
