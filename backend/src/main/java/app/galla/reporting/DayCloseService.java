package app.galla.reporting;
import app.galla.reporting.DayCloseDtos.*;
import java.util.List;
import java.util.UUID;

public interface DayCloseService {
  Current current(UUID tenant, UUID outlet, String date);
  Closing close(UUID tenant, UUID user, String role, CloseIn in);
  List<Closing> recent(UUID tenant, UUID outlet);
  Closing get(UUID tenant, UUID id);
  /** Queues the summary email of a closed day again. */
  Closing resendEmail(UUID tenant, UUID user, UUID id);
  Closing reopen(UUID tenant, UUID user, UUID id, String reason);
  /** The safety net: for outlets with an end-of-day email time that have passed on a day still open, queues a provisional summary once. Returns how many emails were queued. */
  int sendProvisional();
}
