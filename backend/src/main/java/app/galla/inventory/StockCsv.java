package app.galla.inventory;

import java.util.ArrayList;
import java.util.List;

/** Minimal RFC 4180 reader: quoted fields, doubled quotes, commas/newlines inside quotes, CRLF or LF, optional BOM. */
final class StockCsv {
  private StockCsv() {}
  static List<List<String>> parse(String text) {
    var rows = new ArrayList<List<String>>(); var row = new ArrayList<String>(); var cell = new StringBuilder();
    boolean quoted = false, any = false;
    if (text.startsWith("\uFEFF")) text = text.substring(1);
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (quoted) {
        if (c == '"') { if (i + 1 < text.length() && text.charAt(i + 1) == '"') { cell.append('"'); i++; } else quoted = false; }
        else cell.append(c);
      } else if (c == '"') { quoted = true; any = true; }
      else if (c == ',') { row.add(cell.toString()); cell.setLength(0); any = true; }
      else if (c == '\n' || c == '\r') {
        if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
        if (any || cell.length() > 0) { row.add(cell.toString()); rows.add(row); }
        row = new ArrayList<>(); cell.setLength(0); any = false;
      } else { cell.append(c); any = true; }
    }
    if (quoted) throw new IllegalArgumentException("A quote was opened but never closed");
    if (any || cell.length() > 0) { row.add(cell.toString()); rows.add(row); }
    return rows;
  }
}
