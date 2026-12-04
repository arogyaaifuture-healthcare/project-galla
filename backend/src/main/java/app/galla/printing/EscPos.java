package app.galla.printing;
import app.galla.printing.PrintDocument.*;
import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/** Minimal ESC/POS encoder (plan 8.4): initialise, code page, align, bold, double height, feed, partial cut, QR. Text the printer cannot show becomes '?', never an exception. */
public final class EscPos {
  private EscPos() {}
  static int codePageNumber(String cp) {
    return switch (cp == null ? "" : cp.toUpperCase(java.util.Locale.ROOT)) { case "CP850" -> 2; case "CP858" -> 19; case "CP1252" -> 16; default -> 0; };
  }
  static Charset charset(String cp) {
    String name = switch (cp == null ? "" : cp.toUpperCase(java.util.Locale.ROOT)) { case "CP850" -> "IBM850"; case "CP858" -> "IBM00858"; case "CP1252" -> "windows-1252"; default -> "IBM437"; };
    try { return Charset.forName(name); } catch (RuntimeException e) { return StandardCharsets.US_ASCII; }
  }
  static byte[] text(String s, Charset cs) {
    var enc = cs.newEncoder(); var out = new ByteArrayOutputStream();
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c < 0x20 || c == 0x7f) { out.write('?'); continue; }
      if (enc.canEncode(c)) { var bytes = String.valueOf(c).getBytes(cs); out.write(bytes, 0, bytes.length); } else out.write('?');
    }
    return out.toByteArray();
  }
  private static void raw(ByteArrayOutputStream o, int... bytes) { for (int b : bytes) o.write(b); }

  public static byte[] encode(PrintDocument doc, String codePage, boolean openDrawer) {
    var cs = charset(codePage); var o = new ByteArrayOutputStream();
    raw(o, 0x1B, 0x40);                                   // ESC @ initialise
    raw(o, 0x1B, 0x74, codePageNumber(codePage));         // ESC t n code page
    if (openDrawer) raw(o, 0x1B, 0x70, 0x00, 0x19, 0xFA); // ESC p 0 25 250 drawer kick
    for (Block blk : doc.blocks()) {
      switch (blk) {
        case Text t -> {
          raw(o, 0x1B, 0x61, t.align() == Align.CENTER ? 1 : t.align() == Align.RIGHT ? 2 : 0);
          raw(o, 0x1B, 0x45, t.bold() ? 1 : 0);
          raw(o, 0x1D, 0x21, t.big() ? 0x01 : 0x00);
          byte[] b = text(t.text(), cs); o.write(b, 0, b.length); raw(o, 0x0A);
          raw(o, 0x1B, 0x45, 0); raw(o, 0x1D, 0x21, 0); raw(o, 0x1B, 0x61, 0);
        }
        case Rule r -> { byte[] b = text("-".repeat(doc.columns()), cs); o.write(b, 0, b.length); raw(o, 0x0A); }
        case Feed f -> raw(o, 0x1B, 0x64, Math.max(0, Math.min(f.lines(), 10)));
        case Qr q -> {
          byte[] d = q.data().getBytes(StandardCharsets.US_ASCII); int len = Math.min(d.length, 200) + 3;
          raw(o, 0x1B, 0x61, 1);
          raw(o, 0x1D, 0x28, 0x6B, 0x04, 0x00, 0x31, 0x41, 0x32, 0x00);   // model 2
          raw(o, 0x1D, 0x28, 0x6B, 0x03, 0x00, 0x31, 0x43, 0x06);         // module size 6
          raw(o, 0x1D, 0x28, 0x6B, 0x03, 0x00, 0x31, 0x45, 0x31);         // error correction M
          raw(o, 0x1D, 0x28, 0x6B, len & 0xFF, len >> 8, 0x31, 0x50, 0x30); o.write(d, 0, len - 3);
          raw(o, 0x1D, 0x28, 0x6B, 0x03, 0x00, 0x31, 0x51, 0x30);         // print
          raw(o, 0x0A, 0x1B, 0x61, 0);
        }
        case Cut c -> raw(o, 0x1D, 0x56, 0x42, 0x00);   // GS V 66 0 partial cut
      }
    }
    return o.toByteArray();
  }
}
