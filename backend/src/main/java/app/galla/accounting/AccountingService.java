package app.galla.accounting;

import app.galla.accounting.AccountingDtos.*;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Accountant-facing reports and files built from bills, payments and credit notes. Reports are by the outlet's business date; downloads are recorded in the activity log. */
public interface AccountingService {
  List<RegisterRow> register(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  GstSummary gstSummary(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  List<CreditNoteRow> creditNotes(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  Settlement settlement(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  /** A report as CSV. {@code kind} is register, gst, credit-notes or payments. */
  String csv(UUID tenant, UUID user, UUID outlet, String kind, LocalDate from, LocalDate to);
  /** The Tally voucher file for the range. */
  String tally(UUID tenant, UUID user, UUID outlet, LocalDate from, LocalDate to);
  Settings settings(UUID tenant);
  Settings saveSettings(UUID tenant, UUID user, SettingsIn in);
}
