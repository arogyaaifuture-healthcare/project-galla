package app.galla.accounting;

import app.galla.accounting.AccountingDtos.*;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import java.math.BigDecimal;
import java.time.temporal.ChronoUnit;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultAccountingService implements AccountingService {
  static final int MAX_DAYS = 366, MAX_ROWS = 20000;
  private final AccountingRepository repo; private final AuditLog audit;
  DefaultAccountingService(AccountingRepository repo, AuditLog audit) { this.repo = repo; this.audit = audit; }

  private AccountingRepository.OutletInfo check(UUID t, UUID o, LocalDate from, LocalDate to) {
    var info = repo.outlet(t, o).orElseThrow(() -> ApiException.notFound("Outlet"));
    if (from == null || to == null) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "DATES_REQUIRED", "Choose the first and last date.");
    if (to.isBefore(from)) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "DATES_BACKWARDS", "The last date is before the first date.");
    if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "RANGE_TOO_LONG", "Choose at most one year at a time.");
    return info;
  }
  private static BigDecimal sum(List<String> v) { return v.stream().map(BigDecimal::new).reduce(BigDecimal.ZERO, BigDecimal::add); }

  @Override public List<RegisterRow> register(UUID t, UUID o, LocalDate from, LocalDate to) {
    check(t, o, from, to);
    var rows = repo.register(t, o, from, to, MAX_ROWS);
    if (rows.size() > MAX_ROWS) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "TOO_MANY_ROWS", "That is more than " + MAX_ROWS + " bills. Choose fewer days.");
    return rows;
  }
  @Override public GstSummary gstSummary(UUID t, UUID o, LocalDate from, LocalDate to) {
    var info = check(t, o, from, to);
    var b2c = repo.b2cByRate(t, o, from, to); var b2b = repo.b2b(t, o, from, to);
    var taxable = sum(b2c.stream().map(RateRow::taxable).toList()).add(sum(b2b.stream().map(B2bRow::taxable).toList()));
    var tax = sum(b2c.stream().map(RateRow::tax).toList()).add(sum(b2b.stream().map(B2bRow::tax).toList()));
    return new GstSummary(from.toString(), to.toString(), info.gstin(), b2c, b2b, repo.hsn(t, o, from, to), repo.creditNoteTotals(t, o, from, to), taxable.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString(), tax.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
  }
  @Override public List<CreditNoteRow> creditNotes(UUID t, UUID o, LocalDate from, LocalDate to) { check(t, o, from, to); return repo.creditNotes(t, o, from, to); }
  @Override public Settlement settlement(UUID t, UUID o, LocalDate from, LocalDate to) {
    check(t, o, from, to);
    var m = repo.settlement(t, o, from, to);
    return new Settlement(from.toString(), to.toString(), m, sum(m.stream().map(MethodRow::collected).toList()).toPlainString(), sum(m.stream().map(MethodRow::tips).toList()).toPlainString(), sum(m.stream().map(MethodRow::refunded).toList()).toPlainString());
  }

  @Override @Transactional public String csv(UUID t, UUID user, UUID o, String kind, LocalDate from, LocalDate to) {
    var text = switch (kind) {
      case "register" -> AccountingFiles.registerCsv(register(t, o, from, to));
      case "gst" -> AccountingFiles.gstCsv(gstSummary(t, o, from, to));
      case "credit-notes" -> AccountingFiles.creditNotesCsv(creditNotes(t, o, from, to));
      case "payments" -> AccountingFiles.settlementCsv(settlement(t, o, from, to));
      default -> throw ApiException.notFound("Report");
    };
    audit.record(AuditEvent.tenantUser(t, user, "ACCOUNTING_EXPORT", "outlet", o, Map.of("report", kind, "from", from.toString(), "to", to.toString())));
    return text;
  }

  private Map<String, String> ledgersOf(UUID t) {
    var m = new LinkedHashMap<String, String>(AccountingFiles.DEFAULT_LEDGERS);
    repo.ledgers(t).ifPresent((saved) -> saved.forEach((k, v) -> { if (m.containsKey(k) && v != null && !v.isBlank()) m.put(k, v); }));
    return m;
  }
  @Override @Transactional public String tally(UUID t, UUID user, UUID o, LocalDate from, LocalDate to) {
    var info = check(t, o, from, to);
    var xml = AccountingFiles.tallyXml(repo.companyName(t).orElse(""), info.code(), ledgersOf(t), repo.dayRates(t, o, from, to), repo.dayTenders(t, o, from, to), repo.dayBills(t, o, from, to), repo.dayReturns(t, o, from, to));
    audit.record(AuditEvent.tenantUser(t, user, "ACCOUNTING_EXPORT", "outlet", o, Map.of("report", "tally", "from", from.toString(), "to", to.toString())));
    return xml;
  }

  @Override public Settings settings(UUID t) { return new Settings(repo.companyName(t).orElse(""), ledgersOf(t), AccountingFiles.DEFAULT_LEDGERS); }
  @Override @Transactional public Settings saveSettings(UUID t, UUID user, SettingsIn in) {
    var clean = new HashMap<String, String>();
    for (var e : in.ledgers().entrySet()) {
      if (!AccountingFiles.DEFAULT_LEDGERS.containsKey(e.getKey())) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "UNKNOWN_LEDGER", "Unknown ledger setting: " + e.getKey());
      var v = e.getValue().trim();
      if (v.isEmpty() || v.chars().anyMatch(Character::isISOControl)) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "BAD_LEDGER_NAME", "Ledger names cannot be empty or contain line breaks.");
      clean.put(e.getKey(), v);
    }
    if (clean.containsKey("salesTemplate") && !clean.get("salesTemplate").contains("{rate}")) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "BAD_SALES_LEDGER", "The sales ledger name must contain {rate}, for example: Sales {rate}%");
    repo.saveSettings(t, user, in.companyName() == null ? "" : in.companyName().trim(), clean);
    audit.record(AuditEvent.tenantUser(t, user, "ACCOUNTING_SETTINGS_CHANGED", "tenant", t, Map.of("ledgers", clean.size())));
    return settings(t);
  }
}
