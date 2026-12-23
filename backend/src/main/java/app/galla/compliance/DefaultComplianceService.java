package app.galla.compliance;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.compliance.ComplianceDtos.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
class DefaultComplianceService implements ComplianceService {
  static final int MAX_REPORT_DAYS = 366;
  private final ComplianceRepository repo; private final AuditLog audit;
  DefaultComplianceService(ComplianceRepository repo, AuditLog audit) { this.repo = repo; this.audit = audit; }
  private static ApiException bad(String code, String m) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, m); }
  private void outlet(UUID t, UUID o) { if (!repo.outletBelongsToTenant(t, o)) throw ApiException.notFound("Outlet"); }

  @Override @Transactional(readOnly = true) public Today today(UUID t, UUID o) {
    outlet(t, o); var day = repo.today(o);
    return new Today(day, repo.tasks(t, o, day), repo.documents(t, o, day));
  }
  @Override @Transactional public ComplianceCreated addTask(UUID t, UUID user, UUID o, TaskIn in) {
    outlet(t, o);
    boolean temp = "TEMP".equals(in.kind());
    if (temp && (in.minTemp() == null || in.maxTemp() == null)) throw bad("RANGE_REQUIRED", "Enter the lowest and highest safe temperature.");
    if (temp && in.minTemp().compareTo(in.maxTemp()) > 0) throw bad("RANGE_INVALID", "The lowest temperature cannot be above the highest.");
    var id = repo.insertTask(t, o, in.name().trim(), in.kind(), temp ? in.minTemp() : null, temp ? in.maxTemp() : null);
    audit.record(AuditEvent.tenantUser(t, user, "COMPLIANCE_TASK_ADDED", "compliance_task", id, Map.of("kind", in.kind())));
    return new ComplianceCreated(id);
  }
  @Override @Transactional public void removeTask(UUID t, UUID user, UUID task) {
    if (!repo.deactivateTask(t, task)) throw ApiException.notFound("Check");
    audit.record(AuditEvent.tenantUser(t, user, "COMPLIANCE_TASK_REMOVED", "compliance_task", task, Map.of()));
  }
  @Override @Transactional public TaskView log(UUID t, UUID user, UUID task, LogIn in) {
    var o = repo.outletOfTask(t, task); var day = repo.today(o);
    var view = repo.task(t, task, day).orElseThrow(() -> ApiException.notFound("Check"));
    String note = in.note() == null || in.note().isBlank() ? null : in.note().trim();
    boolean out = false; BigDecimal value = null;
    if ("TEMP".equals(view.kind())) {
      if (in.value() == null) throw bad("VALUE_REQUIRED", "Enter the temperature you read.");
      value = in.value(); out = value.compareTo(view.minTemp()) < 0 || value.compareTo(view.maxTemp()) > 0;
      if (out && note == null) throw bad("CORRECTIVE_ACTION_REQUIRED", "That temperature is outside the safe range. Write what you did about it (for example: moved the food, called the technician).");
    }
    boolean done = "TEMP".equals(view.kind()) || in.done();
    repo.insertLog(t, o, task, day, done, value, out, note, user);
    audit.record(AuditEvent.tenantUser(t, user, "COMPLIANCE_LOGGED", "compliance_task", task, Map.of("outOfRange", String.valueOf(out))));
    return repo.task(t, task, day).orElseThrow();
  }
  @Override @Transactional public ComplianceCreated addDocument(UUID t, UUID user, UUID o, DocIn in) {
    outlet(t, o);
    var id = repo.insertDocument(t, o, in.name().trim(), in.number() == null || in.number().isBlank() ? null : in.number().trim(), in.expiresOn());
    audit.record(AuditEvent.tenantUser(t, user, "COMPLIANCE_DOC_ADDED", "compliance_document", id, Map.of()));
    return new ComplianceCreated(id);
  }
  @Override @Transactional public void removeDocument(UUID t, UUID user, UUID doc) {
    if (!repo.deactivateDocument(t, doc)) throw ApiException.notFound("Document");
    audit.record(AuditEvent.tenantUser(t, user, "COMPLIANCE_DOC_REMOVED", "compliance_document", doc, Map.of()));
  }
  @Override @Transactional(readOnly = true) public ComplianceReport report(UUID t, UUID o, LocalDate from, LocalDate to) {
    outlet(t, o);
    if (to.isBefore(from)) throw bad("RANGE_INVALID", "The end date is before the start date.");
    if (java.time.temporal.ChronoUnit.DAYS.between(from, to) > MAX_REPORT_DAYS) throw bad("RANGE_TOO_LONG", "Pick a range of one year or less.");
    var rows = repo.rows(t, o, from, to);
    return new ComplianceReport(from, to, rows.size(), (int) rows.stream().filter(ReportRow::outOfRange).count(), rows, repo.documents(t, o, repo.today(o)));
  }
}
