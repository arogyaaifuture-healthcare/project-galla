package app.galla.reporting;
import app.galla.reporting.ReportsDtos.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Read-only queries behind the reports. A bill belongs to the business date of its order; voided bills are never counted as sales. */
public interface ReportsRepository {
  record OutletClock(String timezone, int dayStartHour) {}
  record Summary(int orders, int bills, int paid, int voided, BigDecimal voidedAmount, BigDecimal subtotal, BigDecimal discounts, BigDecimal serviceCharge,
                 BigDecimal tax, BigDecimal roundOff, BigDecimal grandTotal, BigDecimal amountPaid) {}
  record OutletRef(UUID id, String name, OutletClock clock) {}
  /** The restaurant's active outlets, oldest first. */
  List<OutletRef> activeOutlets(UUID tenant);
  Optional<OutletClock> outletClock(UUID tenant, UUID outlet);
  Summary summary(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  int cancelledOrders(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  List<MethodAmount> byMethod(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  List<TypeAmount> byType(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  List<ItemSale> items(UUID tenant, UUID outlet, LocalDate from, LocalDate to, int limit);
  Extras extras(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  List<DiscountRow> discounts(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  List<VoidRow> voids(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  List<HourRow> hourly(UUID tenant, UUID outlet, LocalDate date, String timezone);
  List<CashierPayment> byCashier(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  List<OrderRow> orders(UUID tenant, UUID outlet, LocalDate from, LocalDate to, String status, String type, int limit);
}
