package app.galla.creditnotes;

import app.galla.creditnotes.CreditNoteDtos.CreditNoteView;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Storage port for credit notes. The database enforces the hard limits (never refund more than was sold) even under parallel requests. */
public interface CreditNoteRepository {
  record BillCtx(UUID id, UUID outletId, String status, BigDecimal grandTotal, BigDecimal totalBeforeRoundOff, String billNumber, Instant generatedAt, String timezone, int dayStartHour, int fiscalYearStartMonth, String roundOffMode) {}
  record Comp(String name, BigDecimal rate, BigDecimal taxable, BigDecimal tax) {}
  /** What earlier credit notes already took from a line; {@code compTax} lines up with the line's components. */
  record Done(BigDecimal qty, BigDecimal gross, BigDecimal taxable, BigDecimal tax, BigDecimal total, List<BigDecimal> compTax) {}
  record Line(UUID id, int lineNo, String type, String name, BigDecimal qty, BigDecimal unitPrice, BigDecimal gross, BigDecimal taxable, BigDecimal tax, BigDecimal total, List<Comp> comps, Done done) {}
  record NewNote(UUID outletId, UUID billId, String fiscalYear, int seq, String number, LocalDate businessDate, String reasonCode, String reason, String method, String reference, UUID shiftId,
      BigDecimal taxable, BigDecimal tax, BigDecimal beforeRound, BigDecimal roundOff, BigDecimal grand, UUID approvedBy, UUID createdBy) {}
  record NewLine(UUID billLineId, BigDecimal qty, BigDecimal gross, BigDecimal discount, BigDecimal taxable, BigDecimal tax, BigDecimal total, boolean restock, List<Comp> comps) {}

  Optional<BillCtx> lockBill(UUID tenant, UUID bill);
  Optional<BillCtx> bill(UUID tenant, UUID bill);
  List<Line> lines(UUID tenant, UUID bill);
  BigDecimal refundedGrand(UUID tenant, UUID bill);
  BigDecimal refundedBeforeRound(UUID tenant, UUID bill);
  List<String> paidMethods(UUID tenant, UUID bill);
  int nextSeq(UUID outlet, String fiscalYear);
  UUID insertNote(UUID tenant, NewNote n);
  void insertLine(UUID tenant, UUID note, NewLine l);
  void releaseCoupon(UUID tenant, UUID bill);
  List<CreditNoteView> forBill(UUID tenant, UUID bill);
  Optional<CreditNoteView> get(UUID tenant, UUID id);
}
