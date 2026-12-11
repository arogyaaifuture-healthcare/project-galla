package app.galla.reporting;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Storage behind the day close. A business date is closed at most once; reopening makes it closable again. */
public interface DayCloseRepository {
  record Outlet(UUID id, String name, String timezone, int dayStartHour, boolean eodEnabled, LocalTime eodTime, List<String> recipients) {}
  record Row(UUID id, UUID outletId, LocalDate date, String status, BigDecimal opening, BigDecimal expected, BigDecimal counted, BigDecimal variance, String summary, Instant closedAt,
             Instant emailQueuedAt, int reopenCount) {}
  record Tenant(UUID tenantId, UUID outletId) {}
  Optional<Outlet> outlet(UUID tenant, UUID outlet);
  Optional<Row> find(UUID tenant, UUID outlet, LocalDate date);
  Optional<Row> byId(UUID tenant, UUID id);
  List<Row> recent(UUID tenant, UUID outlet, int limit);
  /** Cash counted at the last close before {@code date}; zero if there is none. */
  BigDecimal lastCountedCash(UUID tenant, UUID outlet, LocalDate date);
  /** Cash taken on bills of this business date (voided bills excluded). */
  BigDecimal cashTaken(UUID tenant, UUID outlet, LocalDate date);
  int openOrders(UUID tenant, UUID outlet, LocalDate upTo);
  int unpaidBills(UUID tenant, UUID outlet, LocalDate date);
  int openShifts(UUID tenant, UUID outlet);
  /** UPI payments of this business date still waiting for the cashier to confirm. */
  int pendingUpi(UUID tenant, UUID outlet, LocalDate date);
  /** Orders that terminals reported (at their last contact) as not yet sent to Galla. */
  int unsyncedOrders(UUID tenant, UUID outlet);
  int openNumberGaps(UUID tenant, UUID outlet);
  int criticalDifferences(UUID tenant, UUID outlet);
  record Confirmer(String cashier, int count, BigDecimal amount) {}
  List<Confirmer> upiConfirmations(UUID tenant, UUID outlet, LocalDate date);
  /** Closes the date. Empty if it is already closed. */
  Optional<UUID> close(UUID tenant, UUID outlet, LocalDate date, BigDecimal opening, BigDecimal expected, BigDecimal counted, BigDecimal variance, String summaryJson, UUID user, Instant at, boolean forced);
  void markEmailQueued(UUID id, Instant at);
  /** Opens a closed date again. Empty if it was not closed. */
  Optional<Integer> reopen(UUID tenant, UUID id, String reason, UUID user, Instant at);
  boolean dateClosed(UUID tenant, UUID outlet, LocalDate date);
  /** The business date of an order, if it is closed. */
  boolean orderDayClosed(UUID tenant, UUID order);
  /** Outlets that asked for an end-of-day email at a set time. */
  List<Tenant> outletsWithEodEmail();
}
