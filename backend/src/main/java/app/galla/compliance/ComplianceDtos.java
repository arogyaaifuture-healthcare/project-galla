package app.galla.compliance;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
public final class ComplianceDtos {
  private ComplianceDtos() {}
  public record TaskIn(@NotBlank @Size(max = 120) String name, @NotBlank @Pattern(regexp = "CHECK|TEMP") String kind,
      @DecimalMin("-60.0") @DecimalMax("300.0") BigDecimal minTemp, @DecimalMin("-60.0") @DecimalMax("300.0") BigDecimal maxTemp) {}
  public record LogIn(boolean done, @DecimalMin("-60.0") @DecimalMax("300.0") BigDecimal value, @Size(max = 500) String note) {}
  public record DocIn(@NotBlank @Size(max = 120) String name, @Size(max = 60) String number, @NotNull LocalDate expiresOn) {}
  public record LastLog(boolean done, BigDecimal value, boolean outOfRange, String note, String by, Instant at) {}
  public record TaskView(UUID id, String name, String kind, BigDecimal minTemp, BigDecimal maxTemp, boolean loggedToday, LastLog last) {}
  /** state: OK, SOON (within 30 days) or EXPIRED. */
  public record DocView(UUID id, String name, String number, LocalDate expiresOn, long daysLeft, String state) {}
  public record Today(LocalDate date, List<TaskView> tasks, List<DocView> documents) {}
  public record ReportRow(LocalDate date, String task, String kind, boolean done, BigDecimal value, boolean outOfRange, String note, String by, Instant at) {}
  public record ComplianceReport(LocalDate from, LocalDate to, int entries, int outOfRange, List<ReportRow> rows, List<DocView> documents) {}
  public record ComplianceCreated(UUID id) {}
}
