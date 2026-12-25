package app.galla.help;

import java.util.Locale;
import java.util.Set;

/** Which language the home page's demo video starts in. Hindi-speaking states of India get Hindi; the rest of India and the world get English. */
public final class DemoLanguage {
  private DemoLanguage() {}

  private static final Set<String> HINDI_REGIONS = Set.of("uttar pradesh", "delhi", "nct", "national capital territory of delhi", "haryana", "rajasthan", "madhya pradesh", "bihar", "jharkhand", "chhattisgarh", "uttarakhand", "himachal pradesh", "chandigarh", "punjab");
  private static final Set<String> HINDI_CODES = Set.of("UP", "DL", "HR", "RJ", "MP", "BR", "JH", "CT", "CG", "UT", "UK", "HP", "CH", "PB");

  /** "hi" or "en", or null when the visitor's place is not known (the browser then decides). */
  public static String forVisitor(String country, String region, String regionCode) {
    String c = country == null ? "" : country.trim().toUpperCase(Locale.ROOT);
    String r = region == null ? "" : region.trim().toLowerCase(Locale.ROOT);
    String code = regionCode == null ? "" : regionCode.trim().toUpperCase(Locale.ROOT);
    if (!c.isEmpty() && !"IN".equals(c)) return "en";
    if (HINDI_REGIONS.contains(r) || (!code.isEmpty() && HINDI_CODES.contains(code))) return "hi";
    if ("IN".equals(c) || !r.isEmpty()) return "en";
    return null;
  }
}
