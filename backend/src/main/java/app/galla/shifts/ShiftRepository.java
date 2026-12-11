package app.galla.shifts;

import app.galla.shifts.ShiftDtos.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Storage port for cashier shifts and cash movements. */
public interface ShiftRepository {
  record OutletInfo(String timezone, int dayStartHour, boolean shiftsRequired) {}
  record Row(UUID id, UUID outletId, UUID cashierId, String cashierName, UUID deviceId, LocalDate businessDate, String status, Instant openedAt, Instant closedAt, BigDecimal openingFloat,
             BigDecimal countedCash, BigDecimal expectedCash, BigDecimal variance, String handoverTo, String closedBy, String note) {}
  Optional<OutletInfo> outlet(UUID tenant, UUID outlet);
  boolean deviceInOutlet(UUID tenant, UUID outlet, UUID device);
  boolean userInTenant(UUID tenant, UUID user);
  Optional<UUID> openShiftOfCashier(UUID tenant, UUID cashier);
  Optional<UUID> openShiftOfDevice(UUID tenant, UUID device);
  UUID insert(UUID tenant, UUID outlet, UUID device, UUID cashier, LocalDate date, BigDecimal openingFloat, Instant at);
  /** Takes a row lock, so two closes (or a close and a movement) never overlap. */
  Optional<Row> lock(UUID tenant, UUID shift);
  Optional<Row> find(UUID tenant, UUID shift);
  Optional<Row> openOf(UUID tenant, UUID outlet, UUID cashier);
  List<Row> list(UUID tenant, UUID outlet, LocalDate date, UUID onlyCashier);
  Totals totals(UUID tenant, UUID shift);
  List<MethodTotal> byMethod(UUID tenant, UUID shift);
  List<MovementView> movements(UUID tenant, UUID shift);
  UUID insertMovement(UUID tenant, UUID outlet, UUID shift, String kind, BigDecimal amount, String reason, String note, UUID by, Instant at);
  void close(UUID tenant, UUID shift, BigDecimal counted, BigDecimal expected, BigDecimal variance, UUID by, UUID handover, String note, Instant at);
  /** The shift this cashier is working in, locked so it cannot be closed under a payment being saved. */
  Optional<UUID> openShiftForPayment(UUID tenant, UUID outlet, UUID cashier);
}
