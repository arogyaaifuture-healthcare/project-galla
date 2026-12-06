package app.galla.integration;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.common.Money;
import app.galla.integration.ReconDtos.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultReconciliationService implements ReconciliationService {
  static final int MAX_DAYS = 92;
  private static final Set<String> HAS_ORDER = Set.of("ACCEPTED", "PREPARING", "READY", "HANDED_OVER", "CANCELLED");
  private final ReconciliationRepository repo; private final AuditLog audit;
  DefaultReconciliationService(ReconciliationRepository repo, AuditLog audit) { this.repo = repo; this.audit = audit; }
  private static ApiException invalid(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }
  private ReconciliationRepository.Account account(UUID t, UUID id) { return repo.account(t, id).orElseThrow(() -> ApiException.notFound("Integration account")); }
  private static String money(BigDecimal v) { return Money.round(v).toPlainString(); }

  @Override @Transactional public SettlementView settle(UUID t, UUID user, UUID id, SettlementIn in) {
    var o = repo.order(t, id).orElseThrow(() -> ApiException.notFound("Online order"));
    if (in.commissionPercent() == null && in.commissionAmount() == null && in.settlementAmount() == null) throw invalid("NOTHING_TO_SET", "Enter at least one of commission % , commission amount or settlement amount");
    if (!HAS_ORDER.contains(o.status())) throw ApiException.conflict("ORDER_NOT_ACCEPTED", "Settlement figures are entered for orders that were accepted");
    var pct = in.commissionPercent() == null ? null : new BigDecimal(in.commissionPercent());
    if (pct != null && pct.compareTo(BigDecimal.valueOf(100)) > 0) throw invalid("VALIDATION_FAILED", "Commission % cannot be more than 100");
    var com = in.commissionAmount() == null ? null : Money.of(in.commissionAmount()); var set = in.settlementAmount() == null ? null : Money.of(in.settlementAmount());
    repo.setSettlement(t, id, pct, com, set, user);
    var data = new LinkedHashMap<String, Object>(); data.put("externalOrderId", o.externalOrderId());
    if (pct != null) data.put("commissionPercent", pct.toPlainString()); if (com != null) data.put("commissionAmount", money(com)); if (set != null) data.put("settlementAmount", money(set));
    audit.record(AuditEvent.tenantUser(t, user, "PARTNER_SETTLEMENT_ENTERED", "external_order", id, data));
    var row = repo.row(t, id).orElseThrow();
    return new SettlementView(id, row.commissionPercent(), row.commissionAmount(), row.settlementAmount());
  }

  @Override @Transactional public PayoutView addPayout(UUID t, UUID user, PayoutIn in) {
    var acc = account(t, in.accountId());
    if (in.periodTo().isBefore(in.periodFrom())) throw invalid("VALIDATION_FAILED", "The period end cannot be before its start");
    var ref = in.reference() == null || in.reference().isBlank() ? null : in.reference().trim(); var notes = in.notes() == null || in.notes().isBlank() ? null : in.notes().trim();
    var amount = Money.of(in.amountReceived());
    var id = repo.insertPayout(t, acc, in.periodFrom(), in.periodTo(), amount, ref, notes, user);
    var data = new LinkedHashMap<String, Object>(); data.put("accountId", acc.id().toString()); data.put("periodFrom", in.periodFrom().toString()); data.put("periodTo", in.periodTo().toString()); data.put("amountReceived", money(amount));
    audit.record(AuditEvent.tenantUser(t, user, "PARTNER_PAYOUT_ENTERED", "partner_payout", id, data));
    return repo.payout(t, id).orElseThrow();
  }
  @Override public List<PayoutView> payouts(UUID t, UUID accountId) { account(t, accountId); return repo.payouts(t, accountId); }

  @Override public Report report(UUID t, UUID accountId, LocalDate from, LocalDate to) {
    var acc = account(t, accountId);
    if (to.isBefore(from)) throw invalid("VALIDATION_FAILED", "The end date cannot be before the start date");
    if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS) throw new ApiException(HttpStatus.BAD_REQUEST, "REPORT_RANGE_TOO_LARGE", "Choose at most " + MAX_DAYS + " days");
    var orders = repo.orders(t, accountId, from, to);
    var expected = BigDecimal.ZERO; int handed = 0, without = 0;
    for (var o : orders) {
      if (!"HANDED_OVER".equals(o.status())) continue;
      handed++;
      if (o.settlementAmount() == null) without++; else expected = expected.add(new BigDecimal(o.settlementAmount()));
    }
    var received = repo.payoutTotal(t, accountId, from, to);
    var manual = repo.manualOrders(t, acc, from, to);
    var manualTotal = manual.stream().map(m -> new BigDecimal(m.gallaBillTotal())).reduce(BigDecimal.ZERO, BigDecimal::add);
    return new Report(accountId, acc.displayName(), from, to, money(expected), money(received), money(received.subtract(expected)), handed, without, repo.payoutCount(t, accountId, from, to), orders, manual, money(manualTotal));
  }

  /** A cell that starts with = + - @ would be run as a formula by a spreadsheet; platform order ids are not ours, so they are defused. */
  static String cell(String v) {
    if (v == null) return "";
    var s = v.isEmpty() ? v : (("=+-@\t\r".indexOf(v.charAt(0)) >= 0) ? "'" + v : v);
    return s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r") ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
  }
  private static void line(StringBuilder sb, String... cells) { var out = new ArrayList<String>(); for (var c : cells) out.add(cell(c)); sb.append(String.join(",", out)).append("\r\n"); }

  @Override public String csv(UUID t, UUID accountId, LocalDate from, LocalDate to) {
    var r = report(t, accountId, from, to); var sb = new StringBuilder();
    line(sb, "Type", "Order id", "Business date", "Status", "Platform total", "Galla bill total", "Commission %", "Commission amount", "Settlement amount");
    for (var o : r.orders()) line(sb, "ONLINE", o.externalOrderId(), o.businessDate().toString(), o.status(), o.platformTotal(), o.gallaBillTotal(), o.commissionPercent(), o.commissionAmount(), o.settlementAmount());
    for (var m : r.manualOrders()) line(sb, "MANUAL", m.externalRef(), m.businessDate().toString(), "", "", m.gallaBillTotal(), "", "", "");
    line(sb);
    line(sb, "Summary"); line(sb, "Store", r.accountName()); line(sb, "From", from.toString()); line(sb, "To", to.toString());
    line(sb, "Expected (settlement of handed-over orders)", r.expected()); line(sb, "Received (payouts entered for periods inside this range)", r.received()); line(sb, "Difference (received minus expected)", r.difference());
    line(sb, "Handed-over orders", String.valueOf(r.handedOver())); line(sb, "Handed-over orders without a settlement amount", String.valueOf(r.handedOverWithoutSettlement())); line(sb, "Manual partner orders total", r.manualTotal());
    return sb.toString();
  }
}
