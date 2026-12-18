package app.galla.reporting;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/** Shapes of the day-close API. Money is a string with two decimals. */
public final class DayCloseDtos {
  private DayCloseDtos() {}
  public static final String MONEY = "^\\d{1,9}(\\.\\d{1,2})?$";
  /** What stops a clean close: orders still running, bills not yet paid (a warning only) and cashier shifts still open. */
  public record Readiness(int openOrders, int unpaidBills, int openShifts, int pendingUpi, int unsyncedOrders, int openNumberGaps, int criticalDifferences) {}
  public record Current(String outletId, String businessDate, String status, String closingId, String openingCash, String expectedCash, Readiness readiness, int reopenCount) {}
  public record CloseIn(@NotNull UUID outletId, @NotBlank @Pattern(regexp = MONEY, message = "Enter the counted cash as an amount like 2450.50") String countedCash,
      @Pattern(regexp = MONEY, message = "Enter the opening cash as an amount like 2000") String openingCash,
      @Pattern(regexp = "^\\d{4}-\\d{2}-\\d{2}$", message = "Date must look like 2026-12-31") String businessDate, boolean force) {}
  public record ReopenIn(@NotBlank @Size(min = 3, max = 300) String reason) {}
  public record Closing(String id, String outletId, String businessDate, String status, String openingCash, String expectedCash, String countedCash, String cashVariance,
                        JsonNode summary, String closedAt, int reopenCount, boolean emailQueued) {}
  /** The numbers stored with a closed day and shown in the email. Everything is computed by code from the bills. */
  public record Cash(String opening, String expected, String counted, String variance) {}
  /** UPI payments a cashier confirmed by hand: the owner matches these against the bank or UPI statement (plan 21.4). */
  public record UpiConfirmation(String cashier, int count, String amount) {}
  public record OutletRef(String id, String name) {}
  public record Summary(String businessDate, OutletRef outlet, int orders, int cancelledOrders, ReportsDtos.Bills bills, ReportsDtos.Sales sales, String collected, String outstanding,
                        List<ReportsDtos.MethodAmount> byPaymentMethod, List<ReportsDtos.TypeAmount> byOrderType, List<ReportsDtos.ItemSale> topItems, List<UpiConfirmation> manualUpi, Cash cash, List<String> warnings, ReportsDtos.Extras extras) {}
}
