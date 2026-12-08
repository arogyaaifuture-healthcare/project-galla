package app.galla.menutimes;
import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/** Pure time logic of menu times. */
final class MenuWindows {
  private MenuWindows() {}

  /**
   * The window starts on the stated weekday; one that crosses midnight is still on the next morning, so Monday 22:00 to 02:00 is on
   * at Tuesday 01:00. {@code end == start} never matches.
   */
  static boolean inWindow(MenuTimeRepository.Window w, LocalDateTime now) {
    if (w.start().equals(w.end())) return false;
    for (var day : List.of(now.toLocalDate(), now.toLocalDate().minusDays(1))) {
      if (!w.weekdays().contains(day.getDayOfWeek().getValue())) continue;
      var from = day.atTime(w.start());
      var to = w.end().isAfter(w.start()) ? day.atTime(w.end()) : day.plusDays(1).atTime(w.end());
      if (!now.isBefore(from) && now.isBefore(to)) return true;
    }
    return false;
  }
  static String hhmm(java.time.LocalTime t) { return t.toString().substring(0, 5); }
  /** "Breakfast 07:00-11:30" or, when not every day, "Lunch 12:00-15:00 (Mon, Tue)". */
  static String label(MenuTimeRepository.Window w) {
    String base = w.name() + " " + hhmm(w.start()) + "–" + hhmm(w.end());
    Set<Integer> days = new TreeSet<>(w.weekdays());
    if (days.size() == 7) return base;
    return base + " (" + days.stream().map(d -> DayOfWeek.of(d).getDisplayName(TextStyle.SHORT, Locale.ENGLISH)).collect(java.util.stream.Collectors.joining(", ")) + ")";
  }
}
