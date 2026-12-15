package app.galla.customers;

import app.galla.customers.CustomerDtos.*;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReservationRepository {
  boolean tableInOutlet(UUID tenant, UUID outlet, UUID table);
  boolean customerExists(UUID tenant, UUID customer);
  UUID insert(UUID tenant, UUID user, ReservationIn in, String phone, int duration, String source);
  void update(UUID tenant, UUID id, ReservationIn in, String phone, int duration);
  Optional<ReservationView> get(UUID tenant, UUID id);
  List<ReservationView> between(UUID tenant, UUID outlet, Instant from, Instant to);
  /** Moves a reservation to a new status when it is currently in one of the allowed ones. Returns false when it was not. */
  boolean move(UUID tenant, UUID id, String to, String[] from, Instant seatedAt, String cancelReason);
}
