package app.galla.shifts;

import app.galla.shifts.ShiftDtos.*;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ShiftService {
  ShiftView open(UUID tenant, UUID user, String role, OpenIn in);
  /** The signed-in user's own open shift at this outlet, if any. */
  Optional<ShiftView> current(UUID tenant, UUID user, String role, UUID outlet);
  /** Date null = today's business date. Cashiers see only their own shifts. */
  List<ShiftSummary> list(UUID tenant, UUID user, String role, UUID outlet, LocalDate date);
  ShiftView get(UUID tenant, UUID user, String role, UUID shift);
  ShiftView addMovement(UUID tenant, UUID user, String role, UUID shift, MovementIn in);
  ShiftView close(UUID tenant, UUID user, String role, UUID shift, CloseIn in);
}
