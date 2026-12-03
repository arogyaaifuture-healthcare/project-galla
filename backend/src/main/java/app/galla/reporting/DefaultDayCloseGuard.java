package app.galla.reporting;
import app.galla.common.ApiException;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
class DefaultDayCloseGuard implements DayCloseGuard {
  private final DayCloseRepository repo;
  DefaultDayCloseGuard(DayCloseRepository repo) { this.repo = repo; }
  private static ApiException closed() { return ApiException.conflict("DAY_CLOSED", "This business day has been closed. Ask the owner to reopen it."); }
  @Override public void requireOpen(UUID t, UUID outlet, LocalDate date) { if (repo.dateClosed(t, outlet, date)) throw closed(); }
  @Override public void requireOrderDayOpen(UUID t, UUID order) { if (repo.orderDayClosed(t, order)) throw closed(); }
}
