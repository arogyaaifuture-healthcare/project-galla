package app.galla.payment;
import app.galla.payment.PaymentAccountDtos.*;
import java.util.List;
import java.util.UUID;

public interface PaymentAccountService {
  /** The owner sees everything; anyone else sees only the id, label, default flag and active flag. */
  List<View> list(UUID tenant, String role, UUID outlet);
  View add(UUID tenant, UUID user, In in);
  View update(UUID tenant, UUID user, UUID id, Patch patch);
  View makeDefault(UUID tenant, UUID user, UUID id);
  /** Switches the account off (it is never deleted, so past payments keep their record). */
  View deactivate(UUID tenant, UUID user, UUID id);
}
