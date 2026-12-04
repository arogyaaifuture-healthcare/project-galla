package app.galla.printing;
import app.galla.printing.PrintDocument.*;
import java.util.ArrayList;
import java.util.List;

/** Turns bill, KOT and test data into a {@link PrintDocument} (plan section 8). Pure functions: no database, no clock, so every layout is unit-tested. */
public final class PrintLayouts {
  private PrintLayouts() {}
  public static final int COLS_80 = 48, COLS_58 = 32;
  public static int columns(int paperMm) { return paperMm == 58 ? COLS_58 : COLS_80; }

  public record Line(String name, String qty, String rate, String amount, String hsn) {}
  public record Pair(String label, String value) {}
  /** Everything a bill print needs, already formatted. Seller details come from the bill snapshot, never from today's outlet settings. */
  public record BillData(String title, String name, List<String> address, String phone, String gstin, String fssai, String billNumber, String date, String time,
      String where, String cashier, String guests, boolean showHsn, List<Line> lines, List<Pair> totals, String grandLabel, String grand, List<Pair> payments, String footer, boolean duplicate) {}
  public record KotItem(String qty, String name, List<String> extras, String note) {}
  public record KotData(int kotNo, String station, String where, int orderNo, String time, List<KotItem> items, String captain, boolean duplicate) {}

  // ---- helpers
  static String clean(String s) {
    if (s == null) return "";
    var b = new StringBuilder(s.length());
    for (char c : s.toCharArray()) b.append(c == '\n' || c == '\r' || c == '\t' ? ' ' : c);
    return b.toString().trim();
  }
  static String pad(String s, int w) { return s.length() >= w ? s : s + " ".repeat(w - s.length()); }
  static String left(String s, int w) { return s.length() > w ? s.substring(0, w) : pad(s, w); }
  static String right(String s, int w) { return s.length() >= w ? s : " ".repeat(w - s.length()) + s; }
  /** Label on the left, value on the right of one row. A label that does not fit is shortened, never the value. */
  static String row(String label, String value, int cols) {
    String v = clean(value), l = clean(label);
    int room = cols - v.length() - 1;
    if (room < 1) return v.length() > cols ? v.substring(0, cols) : v;
    String shown = l.length() > room ? l.substring(0, room) : l;
    return shown + " ".repeat(cols - shown.length() - v.length()) + v;
  }
  /** Word-wraps at the column width; continuation lines are indented by {@code indent}. A word longer than the width is cut. */
  static List<String> wrap(String text, int width, int indent) {
    var out = new ArrayList<String>(); String t = clean(text);
    if (t.isEmpty()) return out;
    var cur = new StringBuilder();
    for (String word : t.split(" +")) {
      int w = out.isEmpty() ? width : width - indent;
      while (word.length() > w) {
        if (cur.length() > 0) { out.add(prefix(out, indent) + cur); cur.setLength(0); w = width - indent; }
        out.add(prefix(out, indent) + word.substring(0, w)); word = word.substring(w); w = width - indent;
      }
      if (word.isEmpty()) continue;
      if (cur.length() > 0 && cur.length() + 1 + word.length() > w) { out.add(prefix(out, indent) + cur); cur.setLength(0); }
      if (cur.length() > 0) cur.append(' ');
      cur.append(word);
    }
    if (cur.length() > 0) out.add(prefix(out, indent) + cur);
    return out;
  }
  private static String prefix(List<String> out, int indent) { return out.isEmpty() ? "" : " ".repeat(indent); }

  private static void text(List<Block> b, String s, Align a, boolean bold, boolean big) { b.add(new Text(s, a, bold, big)); }
  private static void centered(List<Block> b, String s, int cols, boolean bold, boolean big) {
    int w = big ? cols / 2 : cols;
    for (String l : wrap(s, w, 0)) text(b, l, Align.CENTER, bold, big);
  }

  // ---- bill (plan 8.2 with the 28.A header)
  public static PrintDocument bill(BillData d, int cols) {
    var b = new ArrayList<Block>();
    if (d.duplicate()) centered(b, "** DUPLICATE **", cols, true, false);
    if (!clean(d.title()).isEmpty()) centered(b, d.title().toUpperCase(java.util.Locale.ROOT), cols, true, false);
    centered(b, d.name(), cols, true, true);
    for (String a : d.address()) centered(b, a, cols, false, false);
    if (!clean(d.phone()).isEmpty()) centered(b, "Ph: " + clean(d.phone()), cols, false, false);
    if (!clean(d.gstin()).isEmpty()) centered(b, "GSTIN: " + clean(d.gstin()), cols, false, false);
    if (!clean(d.fssai()).isEmpty()) centered(b, "FSSAI Lic. No.: " + clean(d.fssai()), cols, false, false);
    b.add(new Rule());
    text(b, row("Bill: " + d.billNumber(), "Date: " + d.date(), cols), Align.LEFT, false, false);
    text(b, row(clean(d.where()).isEmpty() ? "" : "Table: " + d.where(), "Time: " + d.time(), cols), Align.LEFT, false, false);
    String cashier = clean(d.cashier()).isEmpty() ? "" : "Cashier: " + clean(d.cashier());
    String guests = clean(d.guests()).isEmpty() ? "" : "Guests: " + clean(d.guests());
    if (!cashier.isEmpty() || !guests.isEmpty()) text(b, row(cashier, guests, cols), Align.LEFT, false, false);
    b.add(new Rule());
    int qtyW = cols >= COLS_80 ? 4 : 3, rateW = cols >= COLS_80 ? 9 : 7, amtW = cols >= COLS_80 ? 11 : 9, nameW = cols - qtyW - rateW - amtW;
    text(b, left("Item", nameW) + right("Qty", qtyW) + right("Rate", rateW) + right("Amount", amtW), Align.LEFT, false, false);
    b.add(new Rule());
    for (Line l : d.lines()) {
      String name = d.showHsn() && !clean(l.hsn()).isEmpty() ? l.name() + " (HSN " + clean(l.hsn()) + ")" : l.name();
      var parts = wrap(name, nameW - 1, 2);
      if (parts.isEmpty()) parts = List.of("");
      text(b, left(parts.get(0), nameW) + right(clean(l.qty()), qtyW) + right(clean(l.rate()), rateW) + right(clean(l.amount()), amtW), Align.LEFT, false, false);
      for (int i = 1; i < parts.size(); i++) text(b, parts.get(i), Align.LEFT, false, false);
    }
    b.add(new Rule());
    for (Pair p : d.totals()) text(b, row(p.label(), p.value(), cols), Align.LEFT, false, false);
    b.add(new Rule());
    text(b, row(d.grandLabel(), d.grand(), big(cols)), Align.LEFT, true, true);
    b.add(new Rule());
    for (Pair p : d.payments()) text(b, row(p.label(), p.value(), cols), Align.LEFT, false, false);
    if (!clean(d.footer()).isEmpty()) centered(b, d.footer(), cols, false, false);
    b.add(new Feed(3)); b.add(new Cut());
    return new PrintDocument("BILL", cols, List.copyOf(b));
  }
  /** Double-height text keeps the normal width, so the grand total row uses the full column count. */
  private static int big(int cols) { return cols; }

  // ---- KOT (plan 8.3): no prices
  public static PrintDocument kot(KotData d, int cols) {
    var b = new ArrayList<Block>();
    if (d.duplicate()) centered(b, "** DUPLICATE **", cols, true, false);
    text(b, row("KOT #" + d.kotNo(), clean(d.station()).isEmpty() ? "" : "Station: " + clean(d.station()), cols), Align.LEFT, true, true);
    text(b, row(clean(d.where()).isEmpty() ? "" : "Table: " + clean(d.where()), "Order #" + d.orderNo() + " " + d.time(), cols), Align.LEFT, false, false);
    b.add(new Rule());
    for (KotItem i : d.items()) {
      var first = wrap(clean(i.qty()) + " x " + i.name(), cols, 4);
      for (String l : first) text(b, l, Align.LEFT, true, false);
      for (String e : i.extras()) for (String l : wrap("+ " + e, cols - 4, 2)) text(b, "    " + l, Align.LEFT, false, false);
      if (!clean(i.note()).isEmpty()) for (String l : wrap("NOTE: " + i.note(), cols - 4, 6)) text(b, "    " + l, Align.LEFT, false, false);
    }
    b.add(new Rule());
    if (!clean(d.captain()).isEmpty()) text(b, "Captain: " + clean(d.captain()), Align.LEFT, false, false);
    b.add(new Feed(3)); b.add(new Cut());
    return new PrintDocument("KOT", cols, List.copyOf(b));
  }

  // ---- test page
  public static PrintDocument test(String printerName, int cols) {
    var b = new ArrayList<Block>();
    centered(b, "GALLA TEST PRINT", cols, true, true);
    centered(b, printerName, cols, false, false);
    b.add(new Rule());
    text(b, "If you can read this, the printer works.", Align.LEFT, false, false);
    text(b, "0123456789 ABCDEFGHIJKLMNOPQRSTUVWXYZ".substring(0, Math.min(cols, 36)), Align.LEFT, false, false);
    b.add(new Qr("https://galla.org.in")); b.add(new Feed(3)); b.add(new Cut());
    return new PrintDocument("TEST", cols, List.copyOf(b));
  }
}
