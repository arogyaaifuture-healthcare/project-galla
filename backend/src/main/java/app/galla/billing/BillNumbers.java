package app.galla.billing;
import java.time.LocalDate;
/** Bill number and fiscal-year rules (plan 5.5). */
public final class BillNumbers {
  private BillNumbers() {}
  /** "2026" when the year starts in January, otherwise "2026-27" for a year starting in April (or any month m). */
  public static String fiscalYear(LocalDate localDate, int startMonth) {
    if (startMonth == 1) return Integer.toString(localDate.getYear());
    int start = localDate.getMonthValue() >= startMonth ? localDate.getYear() : localDate.getYear() - 1;
    return start + "-" + String.format("%02d", (start + 1) % 100);
  }
  public static String billNumber(String series, String fiscalYear, int seq) { return series + "-" + fiscalYear + "-" + String.format("%06d", seq); }
}
