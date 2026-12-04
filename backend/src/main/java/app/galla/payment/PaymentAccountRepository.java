package app.galla.payment;
import app.galla.payment.PaymentAccountDtos.View;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentAccountRepository {
  boolean outletExists(UUID tenant, UUID outlet);
  List<View> list(UUID tenant, UUID outlet);
  Optional<View> find(UUID tenant, UUID id);
  int activeCount(UUID tenant, UUID outlet);
  UUID insert(UUID tenant, UUID outlet, String label, String vpa, String payeeName, boolean isDefault);
  /** Only the fields that are not null change. */
  void update(UUID tenant, UUID id, String label, String vpa, String payeeName, Boolean active);
  /** Makes this the one default account of its outlet. */
  void makeDefault(UUID tenant, UUID outlet, UUID id);
  /** Switches the account off; a switched-off account is never the default. */
  void deactivate(UUID tenant, UUID id);
}
