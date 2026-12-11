package app.galla.shifts;

import java.util.Optional;
import java.util.UUID;

/** Used when a payment is saved: which cashier shift it belongs to, and whether the outlet insists on one. */
public interface ShiftGate {
  /** The shift to stamp on this cashier's payment. Empty when no shift is open and the outlet does not require one; 409 SHIFT_REQUIRED when it does. */
  Optional<UUID> forPayment(UUID tenant, UUID outlet, UUID cashier);
}
