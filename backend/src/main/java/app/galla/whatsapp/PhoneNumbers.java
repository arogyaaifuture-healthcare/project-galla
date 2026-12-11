package app.galla.whatsapp;

import java.util.regex.Pattern;

/**
 * Turns what a cashier types into the international form WhatsApp needs ("+919876543210").
 * This is a careful rule-based check, not a full phone-number library: Indian numbers are checked properly (10 digits, mobiles start 6-9);
 * a number from another country must be typed with its "+" country code and is checked only for a sensible length.
 */
public final class PhoneNumbers {
  private PhoneNumbers() {}
  static final Pattern E164 = Pattern.compile("^\\+[1-9][0-9]{6,14}$");
  /** `e164` is null when the number is not usable; `landline` is true when it is valid but probably not a mobile. */
  public record Result(String e164, boolean landline) { public boolean valid() { return e164 != null; } }
  private static final Result INVALID = new Result(null, false);

  /** @param countryCode the outlet's two-letter country; only "IN" allows a number typed without "+". */
  public static Result normalize(String raw, String countryCode) {
    if (raw == null) return INVALID;
    String s = raw.trim().replaceAll("[\\s().\\-]", "");
    if (s.isEmpty()) return INVALID;
    String plus;
    if (s.startsWith("+")) plus = s;
    else if (s.startsWith("00")) plus = "+" + s.substring(2);
    else {
      if (!s.chars().allMatch(Character::isDigit) || !"IN".equalsIgnoreCase(countryCode)) return INVALID;
      String d = s;
      if (d.length() == 11 && d.startsWith("0")) d = d.substring(1);
      if (d.length() == 12 && d.startsWith("91")) plus = "+" + d;
      else if (d.length() == 10) plus = "+91" + d;
      else return INVALID;
    }
    if (!E164.matcher(plus).matches()) return INVALID;
    if (plus.startsWith("+91")) {
      String national = plus.substring(3);
      if (national.length() != 10 || national.charAt(0) == '0' || national.charAt(0) == '1') return INVALID;
      return new Result(plus, national.charAt(0) < '6');
    }
    return new Result(plus, false);
  }

  /** "+91 ••••• ••210": enough to recognise, not enough to copy. */
  public static String mask(String e164) {
    if (e164 == null || e164.length() < 6) return "";
    int cc = e164.startsWith("+91") ? 3 : 2;
    return e164.substring(0, cc) + " ••••• ••" + e164.substring(e164.length() - 3);
  }
}
