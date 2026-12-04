package app.galla.printing;
import static org.junit.jupiter.api.Assertions.*;
import app.galla.printing.PrintDocument.*;
import app.galla.printing.PrintLayouts.*;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Golden tests for the print layouts and the ESC/POS bytes (plan 8.2 to 8.4). A change to any expected line or byte is a visible change to what restaurants print. */
class PrintingGoldenTest {
  private static BillData bill() {
    return new BillData("Tax Invoice", "Spice Hub", List.of("12 MG Road", "Pune 411001"), "9876543210", "27ABCDE1234F1Z5", "12345678901234", "B-2026-27-000123", "22/11/2026", "21:14", "T4 (Dine-in)", "Asha", "3", true,
        List.of(new Line("Paneer Tikka", "2", "100.00", "200.00", "996331"), new Line("Butter Naan", "4", "40.00", "160.00", null)),
        List.of(new Pair("Subtotal", "360.00"), new Pair("Discount (10%)", "-36.00")), "GRAND TOTAL", "Rs 324.00", List.of(new Pair("Paid: UPI", "324.00")), "Thank you!", false);
  }
  private static List<String> lines(PrintDocument d) {
    var out = new ArrayList<String>();
    for (Block b : d.blocks()) { if (b instanceof Text t) out.add(t.text()); else if (b instanceof Rule) out.add("-".repeat(d.columns())); }
    return out;
  }

  @Test void bill80MatchesThePlanLayout() {
    var rule = "-".repeat(48);
    assertEquals(List.of("TAX INVOICE", "Spice Hub", "12 MG Road", "Pune 411001", "Ph: 9876543210", "GSTIN: 27ABCDE1234F1Z5", "FSSAI Lic. No.: 12345678901234", rule,
        "Bill: B-2026-27-000123          Date: 22/11/2026", "Table: T4 (Dine-in)                  Time: 21:14", "Cashier: Asha                          Guests: 3", rule,
        "Item                     Qty     Rate     Amount", rule,
        "Paneer Tikka (HSN          2   100.00     200.00", "  996331)", "Butter Naan                4    40.00     160.00", rule,
        "Subtotal                                  360.00", "Discount (10%)                            -36.00", rule,
        "GRAND TOTAL                            Rs 324.00", rule, "Paid: UPI                                 324.00", "Thank you!"), lines(PrintLayouts.bill(bill(), 48)));
  }
  @Test void everyBillLineFitsThePaper() {
    for (int cols : new int[] {32, 48}) for (String s : lines(PrintLayouts.bill(bill(), cols))) assertTrue(s.length() <= cols, cols + ": " + s);
  }
  @Test void billShowsHsnOnlyWhenEnabledAndEmptyLabelsAreOmitted() {
    var d = bill();
    var off = new BillData(d.title(), d.name(), d.address(), "", null, null, d.billNumber(), d.date(), d.time(), "", null, null, false, d.lines(), d.totals(), d.grandLabel(), d.grand(), d.payments(), "", true);
    var l = lines(PrintLayouts.bill(off, 48));
    assertEquals("** DUPLICATE **", l.get(0));
    assertTrue(l.stream().noneMatch(s -> s.contains("HSN") || s.startsWith("Ph:") || s.startsWith("GSTIN") || s.startsWith("Cashier") || s.startsWith("Table")));
  }
  @Test void grandTotalIsBigAndBoldAndTheBillEndsWithFeedAndCut() {
    var doc = PrintLayouts.bill(bill(), 48);
    var grand = doc.blocks().stream().filter(b -> b instanceof Text t && t.text().startsWith("GRAND TOTAL")).map(b -> (Text) b).findFirst().orElseThrow();
    assertTrue(grand.big() && grand.bold());
    assertInstanceOf(Feed.class, doc.blocks().get(doc.blocks().size() - 2)); assertInstanceOf(Cut.class, doc.blocks().get(doc.blocks().size() - 1));
  }
  @Test void kotHasNoPricesAndDuplicatesAreStamped() {
    var k = new KotData(14, "Tandoor", "T4", 37, "21:12", List.of(new KotItem("2", "Paneer Tikka", List.of("Extra spicy"), "no onion"), new KotItem("4", "Butter Naan", List.of(), null)), "Ravi", true);
    var l = lines(PrintLayouts.kot(k, 48));
    assertEquals(List.of("** DUPLICATE **", "KOT #14                                                 Station: Tandoor", "Table: T4                                               Order #37 21:12", "-".repeat(48),
        "2 x Paneer Tikka", "    + Extra spicy", "    NOTE: no onion", "4 x Butter Naan", "-".repeat(48), "Captain: Ravi"), l);
  }
  @Test void longNamesWrapOnWordBoundariesWithIndent() {
    assertEquals(List.of("Butter Naan with", "  extra long", "  name"), PrintLayouts.wrap("Butter Naan with extra long name", 16, 2));
    assertEquals(List.of("ABCDEFGH", "  IJKLMN"), PrintLayouts.wrap("ABCDEFGHIJKLMN", 8, 2).stream().map(String::stripTrailing).toList());
    assertEquals(List.of(), PrintLayouts.wrap("   ", 10, 2));
  }
  @Test void rowKeepsTheValueAndShortensTheLabel() {
    assertEquals("Total     10.00", PrintLayouts.row("Total", "10.00", 15));
    assertEquals("Very long 10.00", PrintLayouts.row("Very long label here", "10.00", 15));
    assertEquals("12345", PrintLayouts.row("A", "12345", 5));
  }
  @Test void escPosBytesAreGolden() {
    var doc = new PrintDocument("T", 8, List.of(new Text("Hi", Align.CENTER, true, false), new Rule(), new Feed(2), new Cut()));
    assertEquals("1b401b74001b61011b45011d210048690a1b45001d21001b61002d2d2d2d2d2d2d2d0a1b64021d564200", HexFormat.of().formatHex(EscPos.encode(doc, "CP437", false)));
  }
  @Test void escPosOpensTheDrawerSelectsCodePageAndNeverThrowsOnOddText() {
    var doc = new PrintDocument("T", 8, List.of(new Text("aअ₹b\u0001", Align.RIGHT, false, true), new Qr("https://x.in")));
    byte[] b = EscPos.encode(doc, "CP850", true);
    var hex = HexFormat.of().formatHex(b);
    assertTrue(hex.startsWith("1b401b74021b7000" + "19fa"), hex);            // init, CP850, drawer kick
    assertTrue(hex.contains("1b61021b45001d2101613f3f623f0a"), hex);   // right-aligned "a??b?": unsupported characters become '?'
    assertTrue(hex.contains("1d286b03003143061d286b0300314531"), hex);        // QR size and error correction set
    assertTrue(hex.contains("1d286b0300315130"));                                                              // QR print
    assertEquals(2, EscPos.codePageNumber("CP850")); assertEquals(0, EscPos.codePageNumber(null)); assertEquals(19, EscPos.codePageNumber("cp858")); assertEquals(16, EscPos.codePageNumber("CP1252"));
  }
  @Test void htmlIsEscapedAndSizedToThePaper() {
    var doc = new PrintDocument("BILL", 32, List.of(new Text("<b>&\"x\"</b>", Align.CENTER, true, true), new Rule(), new Qr("u"), new Feed(1), new Cut()));
    var html = HtmlRenderer.render(doc, 58);
    assertTrue(html.contains("size:58mm auto") && html.contains("width:32ch"));
    assertTrue(html.contains("&lt;b&gt;&amp;&quot;x&quot;&lt;/b&gt;") && !html.contains("<b>&"));
    assertTrue(html.contains("class=\"l c b big\""));
  }
  @Test void testPageFitsAndHasAQrCode() {
    var doc = PrintLayouts.test("Counter", 32);
    assertTrue(doc.blocks().stream().anyMatch(b -> b instanceof Qr)); for (String s : lines(doc)) assertTrue(s.length() <= 32, s);
    assertEquals(48, PrintLayouts.columns(80)); assertEquals(32, PrintLayouts.columns(58));
  }
}
