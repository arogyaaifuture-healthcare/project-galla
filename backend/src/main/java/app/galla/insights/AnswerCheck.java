package app.galla.insights;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

/** Rejects an answer that quotes a rupee figure the reports did not return. Conservative on purpose: a held-back answer still shows the real table. */
final class AnswerCheck {
  private AnswerCheck() {}
  private static final Pattern MONEY = Pattern.compile("(?:₹|Rs\\.?|INR)\\s?(\\d[\\d,]*(?:\\.\\d+)?)");
  private static final Pattern NUMBER = Pattern.compile("\\d+(?:\\.\\d+)?");

  static boolean supported(String answer, String evidence) {
    Set<BigDecimal> known = new HashSet<>();
    var n = NUMBER.matcher(evidence.replace(",", ""));
    while (n.find()) known.add(new BigDecimal(n.group()).stripTrailingZeros());
    var m = MONEY.matcher(answer);
    while (m.find()) {
      BigDecimal v;
      try { v = new BigDecimal(m.group(1).replace(",", "")).stripTrailingZeros(); } catch (NumberFormatException e) { return false; }
      if (!known.contains(v)) return false;
    }
    return true;
  }
}
