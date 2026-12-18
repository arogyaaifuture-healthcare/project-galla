package app.galla.reporting;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.common.BusinessDate;
import app.galla.common.Money;
import app.galla.notify.EmailTemplates;
import app.galla.notify.NotificationService;
import app.galla.reporting.DayCloseDtos.*;
import app.galla.reporting.DayCloseRepository.Outlet;
import app.galla.reporting.DayCloseRepository.Row;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Closing the trading day (plan 10 and 11.7): checks, cash reconciliation, the stored summary and the summary email. All numbers come from the bills, never from a model. */
@Service
class DefaultDayCloseService implements DayCloseService {
  /** A discount total above this share of the subtotal is flagged in the summary. */
  static final BigDecimal DISCOUNT_WARNING_PERCENT = BigDecimal.TEN;
  private final DayCloseRepository repo; private final ReportsService reports; private final NotificationService notifications; private final AuditLog audit; private final Clock clock; private final ObjectMapper json; private final app.galla.inventory.StockDigest stock;
  DefaultDayCloseService(DayCloseRepository repo, ReportsService reports, NotificationService notifications, AuditLog audit, Clock clock, ObjectMapper json, app.galla.inventory.StockDigest stock) {
    this.repo = repo; this.reports = reports; this.notifications = notifications; this.audit = audit; this.clock = clock; this.json = json; this.stock = stock;
  }

  private static ApiException unprocessable(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }
  private Outlet outlet(UUID t, UUID o) { return repo.outlet(t, o).orElseThrow(() -> ApiException.notFound("Outlet")); }
  private LocalDate today(Outlet o) { return BusinessDate.of(clock.instant(), o.timezone(), o.dayStartHour()); }
  private LocalDate date(Outlet o, String s) {
    if (s == null || s.isBlank()) return today(o);
    LocalDate d;
    try { d = LocalDate.parse(s.trim()); } catch (DateTimeParseException e) { throw unprocessable("BAD_DATE", "Date must look like 2026-12-31"); }
    if (d.isAfter(today(o))) throw unprocessable("FUTURE_DATE", "You cannot close a day that has not happened yet");
    return d;
  }
  private static String money(BigDecimal v) { return Money.round(v == null ? BigDecimal.ZERO : v).toPlainString(); }
  private static BigDecimal amount(String s, BigDecimal fallback) { return s == null || s.isBlank() ? fallback : Money.round(new BigDecimal(s)); }

  @Override @Transactional(readOnly = true) public Current current(UUID t, UUID outletId, String dateText) {
    var o = outlet(t, outletId); var d = date(o, dateText); var row = repo.find(t, outletId, d);
    boolean closed = row.map(r -> "CLOSED".equals(r.status())).orElse(false);
    BigDecimal opening = closed ? row.get().opening() : row.map(Row::opening).filter(x -> x.signum() > 0).orElseGet(() -> repo.lastCountedCash(t, outletId, d));
    BigDecimal expected = closed ? row.get().expected() : opening.add(repo.cashTaken(t, outletId, d));
    return new Current(outletId.toString(), d.toString(), closed ? "CLOSED" : "OPEN", row.map(r -> r.id().toString()).orElse(null), money(opening), money(expected),
        new Readiness(repo.openOrders(t, outletId, d), repo.unpaidBills(t, outletId, d), repo.openShifts(t, outletId), repo.pendingUpi(t, outletId, d), repo.unsyncedOrders(t, outletId), repo.openNumberGaps(t, outletId), repo.criticalDifferences(t, outletId)), row.map(Row::reopenCount).orElse(0));
  }

  private Summary summary(UUID t, Outlet o, LocalDate d, Cash cash, int openOrders) {
    var day = reports.daily(t, o.id(), d.toString());
    var warnings = new ArrayList<String>();
    if (openOrders > 0) warnings.add(openOrders + (openOrders == 1 ? " order is still open" : " orders are still open"));
    if (day.bills().unpaidCount() > 0) warnings.add(day.bills().unpaidCount() + (day.bills().unpaidCount() == 1 ? " bill is not paid" : " bills are not paid"));
    int pendingUpi = repo.pendingUpi(t, o.id(), d);
    if (pendingUpi > 0) warnings.add(pendingUpi + (pendingUpi == 1 ? " UPI payment was never confirmed" : " UPI payments were never confirmed"));
    int unsynced = repo.unsyncedOrders(t, o.id()), gaps = repo.openNumberGaps(t, o.id()), critical = repo.criticalDifferences(t, o.id());
    if (unsynced > 0) warnings.add(unsynced + (unsynced == 1 ? " order made without internet has not reached Galla yet" : " orders made without internet have not reached Galla yet"));
    if (gaps > 0) warnings.add(gaps + (gaps == 1 ? " bill number from a counter is missing" : " bill numbers from counters are missing") + " (see Terminals)");
    if (critical > 0) warnings.add(critical + (critical == 1 ? " offline bill does not add up and needs checking" : " offline bills do not add up and need checking") + " (see Terminals)");
    var subtotal = new BigDecimal(day.sales().subtotal());
    if (subtotal.signum() > 0) {
      var share = new BigDecimal(day.sales().discounts()).multiply(BigDecimal.valueOf(100)).divide(subtotal, 1, RoundingMode.HALF_UP);
      if (share.compareTo(DISCOUNT_WARNING_PERCENT) > 0) warnings.add("Discounts are " + share.toPlainString() + "% of the subtotal");
    }
    if (cash != null && new BigDecimal(cash.variance()).signum() != 0) warnings.add("Cash is " + (new BigDecimal(cash.variance()).signum() < 0 ? "short" : "over") + " by ₹" + new BigDecimal(cash.variance()).abs().toPlainString());
    return new Summary(d.toString(), new OutletRef(o.id().toString(), o.name()), day.orders(), day.cancelledOrders(), day.bills(), day.sales(), day.collected(), day.outstanding(),
        day.byPaymentMethod(), day.byOrderType(), day.topItems(),
        repo.upiConfirmations(t, o.id(), d).stream().map(c -> new UpiConfirmation(c.cashier(), c.count(), money(c.amount()))).toList(), cash, warnings, day.extras());
  }

  private Map<String, String> mailVars(UUID t, Outlet o, Summary s, boolean provisional) {
    var v = new HashMap<String, String>();
    v.put("outlet", o.name()); v.put("date", s.businessDate()); v.put("provisional", String.valueOf(provisional));
    v.put("bills", String.valueOf(s.bills().count())); v.put("paid", String.valueOf(s.bills().paidCount())); v.put("unpaid", String.valueOf(s.bills().unpaidCount()));
    v.put("voided", String.valueOf(s.bills().voidedCount())); v.put("voidedAmount", s.bills().voidedAmount()); v.put("cancelled", String.valueOf(s.cancelledOrders()));
    v.put("subtotal", s.sales().subtotal()); v.put("discounts", s.sales().discounts()); v.put("tax", s.sales().tax()); v.put("grandTotal", s.sales().grandTotal());
    v.put("collected", s.collected()); v.put("outstanding", s.outstanding());
    v.put("methods", EmailTemplates.rows(s.byPaymentMethod().stream().map(m -> new String[] {m.method(), m.amount()}).toList()));
    v.put("types", EmailTemplates.rows(s.byOrderType().stream().map(m -> new String[] {m.type(), String.valueOf(m.bills()), m.amount()}).toList()));
    v.put("items", EmailTemplates.rows(s.topItems().stream().map(m -> new String[] {m.name(), m.quantity(), m.amount()}).toList()));
    v.put("upiBy", EmailTemplates.rows((s.manualUpi() == null ? List.<UpiConfirmation>of() : s.manualUpi()).stream().map(m -> new String[] {m.cashier(), String.valueOf(m.count()), m.amount()}).toList()));
    v.put("warnings", EmailTemplates.rows(s.warnings().stream().map(w -> new String[] {w}).toList()));
    v.put("extras", extrasText(s.extras()));
    v.put("stock", stock.endOfDayLines(t, o.id(), java.time.LocalDate.parse(s.businessDate())));
    if (s.cash() != null) { v.put("opening", s.cash().opening()); v.put("expected", s.cash().expected()); v.put("counted", s.cash().counted()); v.put("variance", s.cash().variance()); }
    return v;
  }
  private static String extrasText(ReportsDtos.Extras e) {
    if (e == null) return "";
    var sb = new StringBuilder();
    if (e.ncBills() > 0) sb.append("Complimentary (NC) bills: ").append(e.ncBills()).append(", worth ₹").append(e.ncListValue()).append(" at menu prices\n");
    if (e.couponBills() > 0) sb.append("Coupons used: ").append(e.couponBills()).append(", ₹").append(e.couponDiscount()).append(" off\n");
    if (new BigDecimal(e.tipsTotal()).signum() > 0) sb.append("Tips: ₹").append(e.tipsTotal()).append(" (₹").append(e.tipsCash()).append(" in cash). Tips are for staff and are not part of sales.\n");
    if (new BigDecimal(e.packagingTotal()).signum() > 0) sb.append("Packaging charges: ₹").append(e.packagingTotal()).append("\n");
    if (e.openItemLines() > 0) sb.append("Open items sold: ").append(e.openItemLines()).append(" kinds, ₹").append(e.openItemsValue()).append("\n");
    if (e.creditNotes() > 0) sb.append("Refunds (credit notes): ").append(e.creditNotes()).append(", ₹").append(e.creditNoteTotal()).append(" given back\n");
    return sb.toString();
  }
  /** To the addresses the owner chose, or to every active owner if none were chosen. */
  private int queue(UUID t, Outlet o, Map<String, String> vars, String dedupe) {
    return o.recipients().isEmpty() ? notifications.emailOwners(t, "EOD_SUMMARY", vars, dedupe) : notifications.emailAddresses(t, o.recipients(), "EOD_SUMMARY", vars, dedupe);
  }
  private String text(Summary s) { try { return json.writeValueAsString(s); } catch (JsonProcessingException e) { throw new IllegalStateException("Could not store the summary", e); } }
  private JsonNode node(String s) { try { return s == null ? null : json.readTree(s); } catch (JsonProcessingException e) { throw new IllegalStateException("Stored summary is not valid JSON", e); } }
  private Closing view(UUID outlet, Row r) {
    return new Closing(r.id().toString(), outlet.toString(), r.date().toString(), r.status(), money(r.opening()), r.expected() == null ? null : money(r.expected()), r.counted() == null ? null : money(r.counted()),
        r.variance() == null ? null : money(r.variance()), node(r.summary()), r.closedAt() == null ? null : r.closedAt().toString(), r.reopenCount(), r.emailQueuedAt() != null);
  }

  @Override @Transactional public Closing close(UUID t, UUID user, String role, CloseIn in) {
    var o = outlet(t, in.outletId()); var d = date(o, in.businessDate());
    if (repo.dateClosed(t, o.id(), d)) throw ApiException.conflict("DAY_ALREADY_CLOSED", "This day is already closed");
    int shifts = repo.openShifts(t, o.id());
    if (shifts > 0) throw ApiException.conflict("OPEN_SHIFTS_EXIST", "Close the cashier shifts first (" + shifts + " still open)");
    int open = repo.openOrders(t, o.id(), d);
    if (open > 0 && !in.force()) throw ApiException.conflict("OPEN_ORDERS", open + (open == 1 ? " order is still open." : " orders are still open.") + " Bill or cancel them, or ask the owner to close anyway.");
    if (open > 0 && !"OWNER".equals(role)) throw new ApiException(HttpStatus.FORBIDDEN, "FORCE_NOT_ALLOWED", "Only the owner can close the day while orders are still open");
    BigDecimal opening = amount(in.openingCash(), repo.lastCountedCash(t, o.id(), d)), counted = amount(in.countedCash(), BigDecimal.ZERO);
    BigDecimal expected = opening.add(repo.cashTaken(t, o.id(), d)), variance = counted.subtract(expected);
    var cash = new Cash(money(opening), money(expected), money(counted), money(variance));
    var s = summary(t, o, d, cash, open); var now = clock.instant();
    var id = repo.close(t, o.id(), d, opening, expected, counted, variance, text(s), user, now, open > 0)
        .orElseThrow(() -> ApiException.conflict("DAY_ALREADY_CLOSED", "This day is already closed"));
    var row = repo.byId(t, id).orElseThrow();
    audit.record(AuditEvent.tenantUser(t, user, "DAY_CLOSED", "day_closing", id, Map.of("date", d.toString(), "outlet", o.name(), "variance", cash.variance(), "forced", open > 0)));
    int queued = queue(t, o, mailVars(t, o, s, false), "eod:" + o.id() + ":" + d + ":r" + row.reopenCount());
    if (queued > 0) repo.markEmailQueued(id, now);
    return view(o.id(), repo.byId(t, id).orElseThrow());
  }

  @Override @Transactional(readOnly = true) public List<Closing> recent(UUID t, UUID outlet) {
    outlet(t, outlet);
    return repo.recent(t, outlet, 14).stream().map(r -> view(outlet, r)).toList();
  }
  @Override @Transactional(readOnly = true) public Closing get(UUID t, UUID id) { var r = repo.byId(t, id).orElseThrow(() -> ApiException.notFound("Day closing")); return view(r.outletId(), r); }

  @Override @Transactional public Closing resendEmail(UUID t, UUID user, UUID id) {
    var r = repo.byId(t, id).orElseThrow(() -> ApiException.notFound("Day closing"));
    if (!"CLOSED".equals(r.status())) throw ApiException.conflict("NOT_CLOSED", "This day is not closed");
    var o = outlet(t, r.outletId()); var s = readSummary(r);
    int queued = queue(t, o, mailVars(t, o, s, false), "eod:" + o.id() + ":" + r.date() + ":r" + r.reopenCount() + ":resend:" + clock.millis());
    if (queued == 0) throw ApiException.conflict("NO_RECIPIENT", "There is no one to send it to. Add an email address in Settings.");
    repo.markEmailQueued(id, clock.instant());
    audit.record(AuditEvent.tenantUser(t, user, "DAY_CLOSE_EMAIL_RESENT", "day_closing", id, Map.of("date", r.date().toString())));
    return view(o.id(), repo.byId(t, id).orElseThrow());
  }
  private Summary readSummary(Row r) {
    try { return json.readValue(r.summary(), Summary.class); } catch (JsonProcessingException | IllegalArgumentException e) { throw new IllegalStateException("Stored summary could not be read", e); }
  }

  @Override @Transactional public Closing reopen(UUID t, UUID user, UUID id, String reason) {
    var r = repo.byId(t, id).orElseThrow(() -> ApiException.notFound("Day closing"));
    if (reason == null || reason.trim().length() < 3) throw unprocessable("REASON_REQUIRED", "Say why you are reopening this day");
    int n = repo.reopen(t, id, reason.trim(), user, clock.instant()).orElseThrow(() -> ApiException.conflict("NOT_CLOSED", "This day is not closed"));
    audit.record(AuditEvent.tenantUser(t, user, "DAY_REOPENED", "day_closing", id, Map.of("date", r.date().toString(), "reopenCount", n, "reason", reason.trim())));
    return view(r.outletId(), repo.byId(t, id).orElseThrow());
  }

  @Override @Transactional public int sendProvisional() {
    int total = 0; var now = clock.instant();
    for (var c : repo.outletsWithEodEmail()) {
      var o = repo.outlet(c.tenantId(), c.outletId()).orElse(null);
      if (o == null || o.eodTime() == null) continue;
      var d = today(o);
      if (repo.dateClosed(c.tenantId(), o.id(), d)) continue;
      // an email time before the day-start hour (for example 01:00 with a 04:00 start) belongs to the next calendar day
      var due = d.atTime(o.eodTime()).plusDays(o.eodTime().getHour() < o.dayStartHour() ? 1 : 0).atZone(java.time.ZoneId.of(o.timezone())).toInstant();
      if (now.isBefore(due)) continue;
      total += queue(c.tenantId(), o, mailVars(c.tenantId(), o, summary(c.tenantId(), o, d, null, repo.openOrders(c.tenantId(), o.id(), d)), true), "eod-prov:" + o.id() + ":" + d);
    }
    return total;
  }
}
