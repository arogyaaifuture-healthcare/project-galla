package app.galla.compliance;
import app.galla.compliance.ComplianceDtos.*;
import java.time.LocalDate;
import java.util.UUID;
public interface ComplianceService {
  Today today(UUID tenant, UUID outlet);
  ComplianceCreated addTask(UUID tenant, UUID user, UUID outlet, TaskIn in);
  void removeTask(UUID tenant, UUID user, UUID task);
  TaskView log(UUID tenant, UUID user, UUID task, LogIn in);
  ComplianceCreated addDocument(UUID tenant, UUID user, UUID outlet, DocIn in);
  void removeDocument(UUID tenant, UUID user, UUID doc);
  ComplianceReport report(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
}
