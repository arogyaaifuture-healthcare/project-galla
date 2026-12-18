package app.galla.inventory;

import java.time.LocalDate;
import java.util.UUID;

/** A few plain lines about stock for the end-of-day email. Never throws: if stock cannot be read, the lines are empty. */
public interface StockDigest {
  String endOfDayLines(UUID tenant, UUID outlet, LocalDate businessDate);
}
