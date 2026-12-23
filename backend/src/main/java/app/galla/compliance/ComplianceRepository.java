package app.galla.compliance;
import app.galla.compliance.ComplianceDtos.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
public interface ComplianceRepository {
  boolean outletBelongsToTenant(UUID tenant, UUID outlet);
  /** The outlet's own calendar day. */
  LocalDate today(UUID outlet);
  UUID insertTask(UUID tenant, UUID outlet, String name, String kind, BigDecimal min, BigDecimal max);
  boolean deactivateTask(UUID tenant, UUID task);
  List<TaskView> tasks(UUID tenant, UUID outlet, LocalDate day);
  Optional<TaskView> task(UUID tenant, UUID task, LocalDate day);
  UUID outletOfTask(UUID tenant, UUID task);
  void insertLog(UUID tenant, UUID outlet, UUID task, LocalDate day, boolean done, BigDecimal value, boolean outOfRange, String note, UUID user);
  UUID insertDocument(UUID tenant, UUID outlet, String name, String number, LocalDate expires);
  boolean deactivateDocument(UUID tenant, UUID doc);
  List<DocView> documents(UUID tenant, UUID outlet, LocalDate today);
  List<ReportRow> rows(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
}
