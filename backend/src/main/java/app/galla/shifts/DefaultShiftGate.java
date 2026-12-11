package app.galla.shifts;

import app.galla.common.ApiException;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
class DefaultShiftGate implements ShiftGate {
  private final ShiftRepository repo;
  DefaultShiftGate(ShiftRepository repo) { this.repo = repo; }
  @Override public Optional<UUID> forPayment(UUID t, UUID outlet, UUID cashier) {
    var shift = repo.openShiftForPayment(t, outlet, cashier);
    if (shift.isEmpty() && repo.outlet(t, outlet).map(ShiftRepository.OutletInfo::shiftsRequired).orElse(false))
      throw ApiException.conflict("SHIFT_REQUIRED", "Open your cash shift first: this restaurant takes payments inside a shift.");
    return shift;
  }
}
