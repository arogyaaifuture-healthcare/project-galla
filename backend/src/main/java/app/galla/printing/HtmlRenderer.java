package app.galla.printing;
import app.galla.printing.PrintDocument.*;

/** Standalone HTML for browser printing (plan 8.5): monospace, black on white, sized to the paper roll. */
public final class HtmlRenderer {
  private HtmlRenderer() {}
  static String esc(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;"); }
  public static String render(PrintDocument doc, int paperMm) {
    var sb = new StringBuilder(2048);
    sb.append("<!doctype html><html><head><meta charset=\"utf-8\"><title>").append(esc(doc.type())).append("</title><style>")
      .append("@page{size:").append(paperMm).append("mm auto;margin:0}html,body{margin:0;background:#fff;color:#000}")
      .append("body{font:12px/1.25 'Courier New',monospace;width:").append(doc.columns()).append("ch;padding:2mm}")
      .append(".l{white-space:pre;min-height:1.25em}.c{text-align:center}.r{text-align:right}.b{font-weight:bold}.big{font-weight:bold;line-height:1.7}.rule{border-top:1px dashed #000;margin:1mm 0}")
      .append("</style></head><body>");
    for (Block blk : doc.blocks()) {
      switch (blk) {
        case Text t -> sb.append("<div class=\"l").append(t.align() == Align.CENTER ? " c" : t.align() == Align.RIGHT ? " r" : "").append(t.bold() ? " b" : "").append(t.big() ? " big" : "").append("\">").append(esc(t.text())).append("</div>");
        case Rule r -> sb.append("<div class=\"rule\"></div>");
        case Feed f -> sb.append("<div style=\"height:").append(Math.max(0, f.lines())).append("em\"></div>");
        case Qr q -> sb.append("<div class=\"c\">[QR] ").append(esc(q.data())).append("</div>");
        case Cut c -> { }
      }
    }
    return sb.append("</body></html>").toString();
  }
}
