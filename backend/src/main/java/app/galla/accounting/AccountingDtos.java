package app.galla.accounting;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;

/** Shapes for the accounting reports. Money is a string with two decimals. */
public final class AccountingDtos {
  private AccountingDtos() {}
  public record RegisterRow(String date, String billNumber, String status, String customer, String buyerGstin, String taxable, String discount, String serviceCharge,
                            String cgst, String sgst, String igst, String otherTax, String tax, String roundOff, String total, String paidBy) {}
  public record RateRow(String ratePercent, String taxable, String cgst, String sgst, String igst, String otherTax, String tax) {}
  public record B2bRow(String date, String billNumber, String buyerGstin, String buyerName, String placeOfSupply, String taxable, String tax, String total) {}
  public record HsnRow(String hsn, String ratePercent, String quantity, String taxable, String tax) {}
  public record CreditNoteRow(String date, String number, String billNumber, String reason, String refundMethod, String taxable, String tax, String total) {}
  public record CreditNoteTotals(int count, String taxable, String tax, String total) {}
  /** A working paper for the accountant, not a return: B2C by tax rate, B2B invoices, HSN summary and credit notes. */
  public record GstSummary(String from, String to, String gstin, List<RateRow> b2cByRate, List<B2bRow> b2b, List<HsnRow> hsn, CreditNoteTotals creditNotes, String totalTaxable, String totalTax) {}
  public record MethodRow(String method, int payments, String collected, String tips, String refunded, String net) {}
  public record Settlement(String from, String to, List<MethodRow> methods, String totalCollected, String totalTips, String totalRefunded) {}
  public record Settings(String companyName, Map<String, String> ledgers, Map<String, String> defaults) {}
  public record SettingsIn(@Size(max = 120) String companyName, @NotNull Map<String, @Size(min = 1, max = 80) String> ledgers) {}
}
