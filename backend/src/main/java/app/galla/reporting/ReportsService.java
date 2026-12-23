package app.galla.reporting;
import app.galla.reporting.ReportsDtos.*;
import java.util.List;
import java.util.UUID;

public interface ReportsService {
  /** Every active outlet side by side for the owner. Dates default to today. */
  ChainOverview chain(UUID tenant, String from, String to);
  DailySales daily(UUID tenant, UUID outlet, String date);
  List<ItemSale> items(UUID tenant, UUID outlet, String from, String to);
  List<MethodAmount> paymentModes(UUID tenant, UUID outlet, String from, String to);
  List<DiscountRow> discounts(UUID tenant, UUID outlet, String from, String to);
  List<VoidRow> voids(UUID tenant, UUID outlet, String from, String to);
  List<HourRow> hourly(UUID tenant, UUID outlet, String date);
  List<CashierPayment> cashierPayments(UUID tenant, UUID outlet, String from, String to);
  List<OrderRow> orders(UUID tenant, UUID outlet, String from, String to, String status, String type);
  /** One of item-sales, payment-modes, discounts, voids, hourly, daily-sales as CSV text. */
  String csv(UUID tenant, UUID outlet, String report, String from, String to, String date);
}
