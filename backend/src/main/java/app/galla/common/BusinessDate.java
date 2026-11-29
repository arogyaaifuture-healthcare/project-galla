package app.galla.common;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * An outlet's trading day starts at dayStartHour (default 4 am), so a 1 am sale still belongs to the previous business date
 * (plan: outlets.timezone + day_start_hour).
 */
public final class BusinessDate {
  private BusinessDate() {}
  public static LocalDate of(Instant at, ZoneId zone, int dayStartHour) {
    if (dayStartHour < 0 || dayStartHour > 23) throw new IllegalArgumentException("dayStartHour must be 0-23");
    return at.atZone(zone).minusHours(dayStartHour).toLocalDate();
  }
  public static LocalDate of(Instant at, String zone, int dayStartHour) { return of(at, ZoneId.of(zone), dayStartHour); }
}
