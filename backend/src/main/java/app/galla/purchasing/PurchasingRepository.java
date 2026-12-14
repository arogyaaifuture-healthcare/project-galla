package app.galla.purchasing;

import app.galla.purchasing.PurchasingDtos.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Storage port for buying. Every read that takes a tenant is scoped to it. */
public interface PurchasingRepository {
  // purchase orders
  void insertPo(UUID id, UUID tenant, UUID outlet, UUID vendor, String number, LocalDate expected, String notes, BigDecimal total, UUID by);
  void insertPoLine(UUID po, UUID item, BigDecimal qty, BigDecimal price);
  void updatePoHeader(UUID id, UUID vendor, LocalDate expected, String notes, BigDecimal total);
  void deletePoLines(UUID po);
  Optional<PoView> po(UUID tenant, UUID id, boolean lock);
  List<PoSummary> pos(UUID tenant, UUID outlet, String status, int limit);
  void setPoStatus(UUID id, String status, boolean markSent, String reason);
  void addReceived(UUID poLine, BigDecimal delta);
  // goods receipts
  void insertGrn(UUID id, UUID tenant, UUID outlet, UUID vendor, UUID po, String number, String invoice, LocalDate invoiceDate, LocalDate due, BigDecimal subtotal, BigDecimal tax, BigDecimal other, BigDecimal roundOff, BigDecimal total, String notes, UUID by);
  void insertGrnLine(UUID grn, UUID poLine, UUID item, BigDecimal qty, String unit, BigDecimal toBase, BigDecimal qtyBase, BigDecimal price, BigDecimal costBase, BigDecimal amount);
  void updateGrnHeader(UUID id, UUID vendor, UUID po, String invoice, LocalDate invoiceDate, LocalDate due, BigDecimal subtotal, BigDecimal tax, BigDecimal other, BigDecimal roundOff, BigDecimal total, String notes);
  void deleteGrnLines(UUID grn);
  void deleteGrn(UUID id);
  Optional<GrnView> grn(UUID tenant, UUID id, boolean lock);
  List<GrnSummary> grns(UUID tenant, UUID outlet, String status, int limit);
  void setLinePrice(UUID line, BigDecimal percent, boolean alert);
  void markPosted(UUID id, UUID by, Instant at);
  void markVoid(UUID id, String reason);
  boolean invoiceTaken(UUID tenant, UUID vendor, String invoice, UUID exceptGrn);
  boolean hasPayments(UUID grn);
  // vendor payments
  void insertPayment(UUID id, UUID tenant, UUID vendor, UUID outlet, LocalDate paidOn, BigDecimal amount, String method, String reference, UUID by);
  void insertAllocation(UUID payment, UUID grn, BigDecimal amount);
  Optional<VendorPaymentView> payment(UUID tenant, UUID id);
  void voidPayment(UUID id, Instant at);
  List<VendorPaymentView> payments(UUID tenant, UUID vendor, int limit);
  List<PayableRow> openInvoices(UUID tenant, UUID vendor, UUID outlet, LocalDate asOf);
  /** Credit from posted purchase returns, per vendor. */
  Map<UUID, BigDecimal> credits(UUID tenant, UUID vendor);
  // returns
  void insertReturn(UUID id, UUID tenant, UUID outlet, UUID vendor, UUID grn, String number, String reason, BigDecimal credit, UUID by, Instant at);
  void insertReturnLine(UUID ret, UUID item, BigDecimal qtyBase);
  List<ReturnView> returns(UUID tenant, UUID outlet, int limit);
}
