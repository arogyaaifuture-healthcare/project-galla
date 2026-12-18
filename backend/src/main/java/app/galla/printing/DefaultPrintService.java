package app.galla.printing;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.billing.BillingDtos.BillView;
import app.galla.billing.BillingService;
import app.galla.common.ApiException;
import app.galla.printing.PrintDtos.*;
import app.galla.printing.PrintLayouts.*;
import app.galla.printing.PrintRepository.*;
import java.math.BigDecimal;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultPrintService implements PrintService {
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy"), TIME = DateTimeFormatter.ofPattern("HH:mm");
  private final PrintRepository repo; private final BillingService billing; private final AuditLog audit;
  DefaultPrintService(PrintRepository repo, BillingService billing, AuditLog audit) { this.repo = repo; this.billing = billing; this.audit = audit; }

  private static ApiException bad(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }

  @Override public List<PrinterView> printers(UUID t, UUID outlet) {
    if (!repo.outletInTenant(t, outlet)) throw ApiException.notFound("Outlet");
    return repo.printers(t, outlet);
  }
  /** A browser printer needs no address or agent; an agent printer needs both. */
  private void checkConnection(UUID t, UUID outlet, String connection, UUID agent, String address) {
    if ("AGENT".equals(connection)) {
      if (agent == null) throw bad("AGENT_REQUIRED", "Choose the print agent this printer is connected to");
      if (!repo.agentInOutlet(t, outlet, agent)) throw ApiException.notFound("Print agent");
      if (address == null || address.isBlank()) throw bad("ADDRESS_REQUIRED", "Enter the printer address, like tcp://192.168.1.50:9100");
    }
  }
  @Override @Transactional public PrinterView createPrinter(UUID t, UUID user, PrinterIn in) {
    if (!repo.outletInTenant(t, in.outletId())) throw ApiException.notFound("Outlet");
    if (in.stationId() != null && !"KOT".equals(in.purpose())) throw bad("STATION_ONLY_FOR_KOT", "Only kitchen printers can be tied to a station");
    if (in.stationId() != null && !repo.stationInOutlet(t, in.outletId(), in.stationId())) throw ApiException.notFound("Kitchen station");
    checkConnection(t, in.outletId(), in.connection(), in.agentId(), in.deviceAddress());
    var p = repo.insertPrinter(t, in, in.codePage() == null ? "CP437" : in.codePage());
    audit.record(AuditEvent.tenantUser(t, user, "PRINTER_CREATED", "printer", p.id(), Map.of("name", p.name(), "purpose", p.purpose(), "connection", p.connection())));
    return p;
  }
  @Override @Transactional public PrinterView updatePrinter(UUID t, UUID user, UUID id, PrinterPatch patch) {
    var cur = repo.printer(t, id).orElseThrow(() -> ApiException.notFound("Printer"));
    var agent = patch.agentId() != null ? patch.agentId() : cur.agentId();
    var addr = patch.deviceAddress() != null ? patch.deviceAddress() : cur.deviceAddress();
    checkConnection(t, cur.outletId(), cur.connection(), agent, addr);
    var p = repo.updatePrinter(t, id, patch).orElseThrow(() -> ApiException.notFound("Printer"));
    audit.record(AuditEvent.tenantUser(t, user, "PRINTER_UPDATED", "printer", id, Map.of("name", p.name(), "active", p.active())));
    return p;
  }

  /** Browser printers get the page to print; agent printers get a job holding the ESC/POS bytes. */
  private PrintResult deliver(UUID t, UUID outlet, PrinterView printer, PrintDocument doc, String docType, UUID ref) {
    if (printer == null || "BROWSER".equals(printer.connection())) return new PrintResult("HTML", null, HtmlRenderer.render(doc, printer == null ? 80 : printer.paperWidthMm()));
    byte[] bytes = EscPos.encode(doc, printer.codePage(), printer.opensCashDrawer() && "BILL".equals(docType));
    return new PrintResult("JOB", repo.insertJob(t, outlet, printer.id(), docType, ref, bytes), null);
  }
  private PrinterView usable(UUID t, UUID outlet, UUID id, String purpose) {
    var p = repo.printer(t, id).orElseThrow(() -> ApiException.notFound("Printer"));
    if (!p.outletId().equals(outlet)) throw ApiException.notFound("Printer");
    if (!p.active()) throw ApiException.conflict("PRINTER_INACTIVE", "This printer is switched off");
    if (!purpose.equals(p.purpose())) throw bad("WRONG_PRINTER", "This printer is set up for " + (purpose.equals("BILL") ? "kitchen tickets, not bills" : "bills, not kitchen tickets"));
    return p;
  }

  @Override @Transactional public PrintResult test(UUID t, UUID user, UUID printerId) {
    var p = repo.printer(t, printerId).orElseThrow(() -> ApiException.notFound("Printer"));
    var r = deliver(t, p.outletId(), p, PrintLayouts.test(p.name(), PrintLayouts.columns(p.paperWidthMm())), "TEST", null);
    audit.record(AuditEvent.tenantUser(t, user, "PRINTER_TEST", "printer", printerId, Map.of("mode", r.mode())));
    return r;
  }

  @Override @Transactional public PrintResult printBill(UUID t, UUID user, UUID billId, PrintIn in) {
    var outlet = repo.billOutlet(t, billId).orElseThrow(() -> ApiException.notFound("Bill"));
    var printer = in.printerId() != null ? usable(t, outlet, in.printerId(), "BILL") : repo.defaultPrinter(t, outlet, "BILL", null).orElse(null);
    var bill = billing.get(t, billId); var meta = repo.billMeta(t, billId).orElseThrow(() -> ApiException.notFound("Bill"));
    int cols = PrintLayouts.columns(printer == null ? 80 : printer.paperWidthMm());
    var r = deliver(t, outlet, printer, PrintLayouts.bill(billData(bill, meta, Boolean.TRUE.equals(in.duplicate())), cols), "BILL", billId);
    audit.record(AuditEvent.tenantUser(t, user, "BILL_PRINTED", "bill", billId, Map.of("mode", r.mode(), "duplicate", Boolean.TRUE.equals(in.duplicate()))));
    return r;
  }

  @Override @Transactional public PrintResult printKot(UUID t, UUID user, UUID kotId, PrintIn in) {
    var k = repo.kotMeta(t, kotId).orElseThrow(() -> ApiException.notFound("Kitchen ticket"));
    var printer = in.printerId() != null ? usable(t, k.outletId(), in.printerId(), "KOT") : repo.defaultPrinter(t, k.outletId(), "KOT", k.stationId()).orElse(null);
    int cols = PrintLayouts.columns(printer == null ? 80 : printer.paperWidthMm());
    var r = deliver(t, k.outletId(), printer, PrintLayouts.kot(kotData(k, Boolean.TRUE.equals(in.duplicate())), cols), "KOT", kotId);
    audit.record(AuditEvent.tenantUser(t, user, "KOT_PRINTED", "kot", kotId, Map.of("mode", r.mode(), "duplicate", Boolean.TRUE.equals(in.duplicate()))));
    return r;
  }

  @Override @Transactional public void autoPrintKots(UUID t, UUID user, List<UUID> kots) {
    for (UUID id : kots) {
      var k = repo.kotMeta(t, id).orElse(null);
      if (k == null) continue;
      var printer = repo.defaultPrinter(t, k.outletId(), "KOT", k.stationId()).orElse(null);
      if (printer == null || !"AGENT".equals(printer.connection())) continue;
      var r = deliver(t, k.outletId(), printer, PrintLayouts.kot(kotData(k, false), PrintLayouts.columns(printer.paperWidthMm())), "KOT", id);
      audit.record(AuditEvent.tenantUser(t, user, "KOT_PRINTED", "kot", id, Map.of("mode", r.mode(), "auto", true)));
    }
  }

  // ---- building the documents
  private static String ascii(String s, String fallback) { return s != null && s.chars().allMatch(c -> c < 128) && !s.isBlank() ? s.trim() : fallback; }
  private static String pretty(String type) { return switch (type == null ? "" : type) { case "DINE_IN" -> "Dine-in"; case "TAKEAWAY" -> "Takeaway"; case "DELIVERY" -> "Delivery"; default -> ""; }; }
  private static String where(String table, String type) { return table != null ? table + " (" + pretty(type) + ")" : pretty(type); }
  private static boolean nonZero(String v) { return v != null && new BigDecimal(v).signum() != 0; }

  static BillData billData(BillView b, BillMeta m, boolean duplicate) {
    String cur = ascii(m.outlet().currency(), "Rs"); var zone = ZoneId.of(m.outlet().timezone());
    var h = b.header(); var lines = new ArrayList<Line>();
    for (var l : b.lines()) lines.add(new Line(l.name(), "ITEM".equals(l.type()) ? l.quantity() : "", "ITEM".equals(l.type()) ? l.unitPrice() : "", l.gross(), l.hsn()));
    var totals = new ArrayList<Pair>(); totals.add(new Pair("Subtotal", b.subtotal()));
    if (nonZero(b.discountTotal())) totals.add(new Pair((b.couponCode() != null ? "Coupon " + b.couponCode() : "Discount") + ("PERCENT".equals(b.discountType()) && b.discountValue() != null ? " (" + new BigDecimal(b.discountValue()).stripTrailingZeros().toPlainString() + "%)" : ""), "-" + b.discountTotal()));
    if (nonZero(b.serviceChargeTotal())) totals.add(new Pair("Service charge", b.serviceChargeTotal()));
    for (var t : b.taxSummary()) totals.add(new Pair(t.name() + " " + t.ratePercent() + "%", t.amount()));
    if (nonZero(b.roundOff())) totals.add(new Pair("Round off", b.roundOff()));
    var paid = new ArrayList<Pair>();
    for (var p : b.payments()) if (!"FAILED".equals(p.status()) && !"CANCELLED".equals(p.status()) && !"EXPIRED".equals(p.status()) && !"PENDING".equals(p.status())) paid.add(new Pair("Paid: " + p.method(), p.amount()));
    if (b.complimentary()) paid.add(new Pair("COMPLIMENTARY" + (b.ncReasonCode() == null ? "" : " - " + b.ncReasonCode().replace('_', ' ').toLowerCase()), "0.00"));
    if (nonZero(b.tipTotal())) paid.add(new Pair("Tip (not part of bill)", b.tipTotal()));
    String title = h == null ? null : h.documentTitle() == null ? null : switch (h.documentTitle()) { case "TAX_INVOICE" -> "Tax Invoice"; case "BILL_OF_SUPPLY" -> "Bill of Supply"; case "INVOICE" -> "Invoice"; default -> null; };
    if ("VOID".equals(b.status())) title = "VOID";
    String name = h != null && h.legalName() != null && !h.legalName().isBlank() ? h.legalName() : m.outlet().name();
    return new BillData(title, name, m.outlet().address(), m.outlet().phone(), h == null ? null : h.gstin(), h == null ? null : h.fssai(), b.billNumber(), DATE.format(b.generatedAt().atZone(zone)), TIME.format(b.generatedAt().atZone(zone)),
        where(m.table(), m.orderType()), m.cashier(), m.guests(), h != null && h.printHsn(), lines, totals, "GRAND TOTAL", cur + " " + b.grandTotal(), paid, m.outlet().footer(), duplicate);
  }

  static KotData kotData(KotMeta k, boolean duplicate) {
    var zone = ZoneId.of(k.timezone());
    return new KotData(k.kotNo(), k.station(), k.table() == null ? "" : k.table(), k.orderNo(), TIME.format(k.createdAt().atZone(zone)),
        k.lines().stream().map(l -> new KotItem(l.qty(), l.name(), l.extras(), l.note())).toList(), k.captain(), duplicate);
  }
}
