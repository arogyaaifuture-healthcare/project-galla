package app.galla.accounting;

import app.galla.accounting.AccountingDtos.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Read-only queries for the accounting reports, plus the small settings table. Dates are business dates of the outlet. */
public interface AccountingRepository {
  record OutletInfo(String code, String name, String gstin) {}
  /** One day's sales of one tax rate, from bills that are not void. */
  record DayRate(LocalDate date, BigDecimal rate, BigDecimal taxable, BigDecimal cgst, BigDecimal sgst, BigDecimal igst, BigDecimal other) {}
  record DayTender(LocalDate date, String method, BigDecimal amount) {}
  record DayBills(LocalDate date, int bills, BigDecimal grandTotal) {}
  /** Credit notes of one day by how the money went back. */
  record DayReturn(LocalDate date, String method, BigDecimal taxable, BigDecimal tax, BigDecimal total) {}

  Optional<OutletInfo> outlet(UUID tenant, UUID outlet);
  /** At most {@code limit + 1} rows, so the caller can tell the range is too big. */
  List<RegisterRow> register(UUID tenant, UUID outlet, LocalDate from, LocalDate to, int limit);
  List<RateRow> b2cByRate(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  List<B2bRow> b2b(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  List<HsnRow> hsn(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  CreditNoteTotals creditNoteTotals(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  List<CreditNoteRow> creditNotes(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  List<MethodRow> settlement(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  List<DayRate> dayRates(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  List<DayTender> dayTenders(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  List<DayBills> dayBills(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  List<DayReturn> dayReturns(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  Optional<Map<String, String>> ledgers(UUID tenant);
  Optional<String> companyName(UUID tenant);
  void saveSettings(UUID tenant, UUID user, String companyName, Map<String, String> ledgers);
}
