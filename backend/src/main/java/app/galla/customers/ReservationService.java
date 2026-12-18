package app.galla.customers;

import app.galla.customers.CustomerDtos.*;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface ReservationService {
  ReservationView create(UUID tenant, UUID user, ReservationIn in);
  ReservationView update(UUID tenant, UUID user, UUID id, ReservationIn in);
  List<ReservationView> day(UUID tenant, UUID outlet, LocalDate date);
  /** action is confirm, seat, complete, cancel or no-show. */
  ReservationView act(UUID tenant, UUID user, UUID id, String action, String reason);
}
