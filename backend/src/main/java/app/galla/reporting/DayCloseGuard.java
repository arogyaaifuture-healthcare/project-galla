package app.galla.reporting;
import java.time.LocalDate;
import java.util.UUID;

/** Orders and bills call this so nothing is added to a business date that has been closed (409 DAY_CLOSED). */
public interface DayCloseGuard {
  void requireOpen(UUID tenant, UUID outlet, LocalDate businessDate);
  void requireOrderDayOpen(UUID tenant, UUID order);
}
