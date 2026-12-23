package app.galla.compliance;
import app.galla.compliance.ComplianceDtos.*;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
@Repository
class JdbcComplianceRepository implements ComplianceRepository {
  private final JdbcClient db;
  JdbcComplianceRepository(JdbcClient db) { this.db = db; }
  private static final String TASK_SELECT = """
      SELECT k.id, k.name, k.kind, k.min_temp, k.max_temp,
             l.id IS NOT NULL AS logged_today, l.done, l.value, l.out_of_range, l.note, u.full_name AS by_name, l.created_at AS at
      FROM compliance_tasks k
      LEFT JOIN LATERAL (SELECT * FROM compliance_logs x WHERE x.task_id=k.id AND x.log_date=:d ORDER BY x.created_at DESC LIMIT 1) l ON true
      LEFT JOIN users u ON u.id=l.user_id
      """;
  private static TaskView task(ResultSet r) throws SQLException {
    boolean logged = r.getBoolean("logged_today");
    var last = logged ? new LastLog(r.getBoolean("done"), r.getBigDecimal("value"), r.getBoolean("out_of_range"), r.getString("note"), r.getString("by_name"), r.getTimestamp("at").toInstant()) : null;
    return new TaskView(r.getObject("id", UUID.class), r.getString("name"), r.getString("kind"), r.getBigDecimal("min_temp"), r.getBigDecimal("max_temp"), logged, last);
  }
  @Override public boolean outletBelongsToTenant(UUID t, UUID o) { return db.sql("SELECT count(*) FROM outlets WHERE id=:o AND tenant_id=:t").param("o", o).param("t", t).query(Integer.class).single() == 1; }
  @Override public LocalDate today(UUID o) { return db.sql("SELECT (now() AT TIME ZONE timezone)::date FROM outlets WHERE id=:o").param("o", o).query(LocalDate.class).single(); }
  @Override public UUID insertTask(UUID t, UUID o, String name, String kind, BigDecimal min, BigDecimal max) {
    return db.sql("INSERT INTO compliance_tasks(tenant_id,outlet_id,name,kind,min_temp,max_temp) VALUES (:t,:o,:n,:k,:a,:b) RETURNING id")
        .param("t", t).param("o", o).param("n", name).param("k", kind).param("a", min).param("b", max).query(UUID.class).single();
  }
  @Override public boolean deactivateTask(UUID t, UUID id) { return db.sql("UPDATE compliance_tasks SET active=false WHERE id=:i AND tenant_id=:t AND active").param("i", id).param("t", t).update() == 1; }
  @Override public List<TaskView> tasks(UUID t, UUID o, LocalDate day) {
    return db.sql(TASK_SELECT + " WHERE k.tenant_id=:t AND k.outlet_id=:o AND k.active ORDER BY k.created_at, k.name").param("t", t).param("o", o).param("d", day).query((r, i) -> task(r)).list();
  }
  @Override public Optional<TaskView> task(UUID t, UUID id, LocalDate day) {
    return db.sql(TASK_SELECT + " WHERE k.tenant_id=:t AND k.id=:i AND k.active").param("t", t).param("i", id).param("d", day).query((r, i) -> task(r)).optional();
  }
  @Override public UUID outletOfTask(UUID t, UUID id) {
    return db.sql("SELECT outlet_id FROM compliance_tasks WHERE id=:i AND tenant_id=:t AND active").param("i", id).param("t", t).query(UUID.class).optional().orElseThrow(() -> app.galla.common.ApiException.notFound("Check"));
  }
  @Override public void insertLog(UUID t, UUID o, UUID task, LocalDate day, boolean done, BigDecimal value, boolean out, String note, UUID user) {
    db.sql("INSERT INTO compliance_logs(tenant_id,outlet_id,task_id,log_date,done,value,out_of_range,note,user_id) VALUES (:t,:o,:k,:d,:done,:v,:x,:n,:u)")
        .param("t", t).param("o", o).param("k", task).param("d", day).param("done", done).param("v", value).param("x", out).param("n", note).param("u", user).update();
  }
  @Override public UUID insertDocument(UUID t, UUID o, String name, String number, LocalDate expires) {
    return db.sql("INSERT INTO compliance_documents(tenant_id,outlet_id,name,number,expires_on) VALUES (:t,:o,:n,:c,:e) RETURNING id")
        .param("t", t).param("o", o).param("n", name).param("c", number).param("e", expires).query(UUID.class).single();
  }
  @Override public boolean deactivateDocument(UUID t, UUID id) { return db.sql("UPDATE compliance_documents SET active=false WHERE id=:i AND tenant_id=:t AND active").param("i", id).param("t", t).update() == 1; }
  @Override public List<DocView> documents(UUID t, UUID o, LocalDate today) {
    return db.sql("SELECT id, name, number, expires_on FROM compliance_documents WHERE tenant_id=:t AND outlet_id=:o AND active ORDER BY expires_on, name").param("t", t).param("o", o)
        .query((r, i) -> {
          var exp = r.getObject("expires_on", LocalDate.class); long left = ChronoUnit.DAYS.between(today, exp);
          return new DocView(r.getObject("id", UUID.class), r.getString("name"), r.getString("number"), exp, left, left < 0 ? "EXPIRED" : left <= 30 ? "SOON" : "OK");
        }).list();
  }
  @Override public List<ReportRow> rows(UUID t, UUID o, LocalDate from, LocalDate to) {
    return db.sql("""
        SELECT l.log_date, k.name, k.kind, l.done, l.value, l.out_of_range, l.note, u.full_name AS by_name, l.created_at
        FROM compliance_logs l JOIN compliance_tasks k ON k.id=l.task_id LEFT JOIN users u ON u.id=l.user_id
        WHERE l.tenant_id=:t AND l.outlet_id=:o AND l.log_date BETWEEN :f AND :e ORDER BY l.log_date, l.created_at LIMIT 5000""")
        .param("t", t).param("o", o).param("f", from).param("e", to)
        .query((r, i) -> new ReportRow(r.getObject("log_date", LocalDate.class), r.getString("name"), r.getString("kind"), r.getBoolean("done"), r.getBigDecimal("value"), r.getBoolean("out_of_range"), r.getString("note"), r.getString("by_name"), r.getTimestamp("created_at").toInstant())).list();
  }
}
