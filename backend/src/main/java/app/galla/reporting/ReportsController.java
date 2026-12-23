package app.galla.reporting;
import app.galla.reporting.ReportsDtos.*;
import app.galla.security.CurrentUser;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Sales reports for the owner and the manager. Everything is read-only and scoped to the signed-in restaurant. */
@RestController @RequestMapping("/api/v1/reports") @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
public class ReportsController {
  private final ReportsService reports;
  public ReportsController(ReportsService reports) { this.reports = reports; }
  private static UUID tenant() { return CurrentUser.get().tenantId(); }

  /** All outlets side by side. Owner only: a manager sees their own outlet through the other reports. */
  @GetMapping("/outlets-overview") @PreAuthorize("hasRole('OWNER')") ChainOverview chain(@RequestParam(required = false) String from, @RequestParam(required = false) String to) { return reports.chain(tenant(), from, to); }
  @GetMapping("/daily-sales") DailySales daily(@RequestParam UUID outletId, @RequestParam(required = false) String date) { return reports.daily(tenant(), outletId, date); }
  @GetMapping("/item-sales") List<ItemSale> items(@RequestParam UUID outletId, @RequestParam(required = false) String from, @RequestParam(required = false) String to) { return reports.items(tenant(), outletId, from, to); }
  @GetMapping("/payment-modes") List<MethodAmount> modes(@RequestParam UUID outletId, @RequestParam(required = false) String from, @RequestParam(required = false) String to) { return reports.paymentModes(tenant(), outletId, from, to); }
  @GetMapping("/discounts") List<DiscountRow> discounts(@RequestParam UUID outletId, @RequestParam(required = false) String from, @RequestParam(required = false) String to) { return reports.discounts(tenant(), outletId, from, to); }
  @GetMapping("/voids") List<VoidRow> voids(@RequestParam UUID outletId, @RequestParam(required = false) String from, @RequestParam(required = false) String to) { return reports.voids(tenant(), outletId, from, to); }
  @GetMapping("/hourly") List<HourRow> hourly(@RequestParam UUID outletId, @RequestParam(required = false) String date) { return reports.hourly(tenant(), outletId, date); }

  @GetMapping("/cashier-payments") List<CashierPayment> cashierPayments(@RequestParam UUID outletId, @RequestParam(required = false) String from, @RequestParam(required = false) String to) { return reports.cashierPayments(tenant(), outletId, from, to); }
  @GetMapping("/orders") List<OrderRow> orders(@RequestParam UUID outletId, @RequestParam(required = false) String from, @RequestParam(required = false) String to,
      @RequestParam(required = false) String status, @RequestParam(required = false) String type) { return reports.orders(tenant(), outletId, from, to, status, type); }

  @GetMapping("/{report}/export")
  ResponseEntity<byte[]> export(@PathVariable String report, @RequestParam UUID outletId, @RequestParam(required = false) String from, @RequestParam(required = false) String to,
                                @RequestParam(required = false) String date, @RequestParam(defaultValue = "csv") String format) {
    if (!"csv".equals(format)) throw new app.galla.common.ApiException(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY, "BAD_FORMAT", "Only csv is available");
    String body = reports.csv(tenant(), outletId, report, from, to, date);
    return ResponseEntity.ok().contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
        .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("galla-" + report + ".csv").build().toString())
        .body(body.getBytes(StandardCharsets.UTF_8));
  }
}
