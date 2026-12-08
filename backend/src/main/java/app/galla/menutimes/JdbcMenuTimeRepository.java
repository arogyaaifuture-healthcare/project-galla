package app.galla.menutimes;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcMenuTimeRepository implements MenuTimeRepository {
  private static final String SELECT = "SELECT m.id, m.name, m.weekdays::text AS weekdays, m.start_time, m.end_time, m.category_ids::text AS category_ids, m.active, "
      + "ARRAY(SELECT c.name FROM menu_categories c WHERE c.outlet_id = m.outlet_id AND c.id = ANY(m.category_ids) ORDER BY c.sort_order, c.name)::text AS category_names FROM menu_times m ";
  private final JdbcClient db;
  JdbcMenuTimeRepository(JdbcClient db) { this.db = db; }

  private static List<String> parts(String pgArray) { var s = pgArray.substring(1, pgArray.length() - 1); return s.isEmpty() ? List.of() : Arrays.asList(s.split(",")); }
  private static String pg(java.util.Collection<?> values) { return values.stream().map(String::valueOf).collect(Collectors.joining(",", "{", "}")); }
  private static Stored stored(ResultSet r, int i) throws SQLException {
    Set<Integer> days = parts(r.getString("weekdays")).stream().map(Integer::valueOf).collect(Collectors.toCollection(TreeSet::new));
    Set<UUID> cats = parts(r.getString("category_ids")).stream().map(UUID::fromString).collect(Collectors.toCollection(TreeSet::new));
    var w = new Window(r.getObject("id", UUID.class), r.getString("name"), days, r.getObject("start_time", LocalTime.class), r.getObject("end_time", LocalTime.class), cats, r.getBoolean("active"));
    return new Stored(w, categoryNames(r.getString("category_names")));
  }
  /** Names come back as a Postgres text array: quoted when they hold a comma, space or quote. */
  private static List<String> categoryNames(String pgArray) {
    var s = pgArray.substring(1, pgArray.length() - 1); var out = new java.util.ArrayList<String>(); var cur = new StringBuilder(); boolean quoted = false, esc = false;
    for (char ch : s.toCharArray()) {
      if (esc) { cur.append(ch); esc = false; }
      else if (ch == '\\' && quoted) esc = true;
      else if (ch == '"') quoted = !quoted;
      else if (ch == ',' && !quoted) { out.add(cur.toString()); cur.setLength(0); }
      else cur.append(ch);
    }
    if (!s.isEmpty()) out.add(cur.toString());
    return out;
  }

  @Override public Optional<String> outletTimezone(UUID t, UUID outlet) { return db.sql("SELECT timezone FROM outlets WHERE id=:o AND tenant_id=:t").param("o", outlet).param("t", t).query(String.class).optional(); }
  @Override public Optional<UUID> windowOutlet(UUID t, UUID id) { return db.sql("SELECT outlet_id FROM menu_times WHERE id=:i AND tenant_id=:t").param("i", id).param("t", t).query(UUID.class).optional(); }
  @Override public int categoriesInOutlet(UUID t, UUID outlet, java.util.Collection<UUID> categories) {
    return categories.isEmpty() ? 0 : db.sql("SELECT count(*) FROM menu_categories WHERE tenant_id=:t AND outlet_id=:o AND id = ANY(CAST(:ids AS uuid[]))").param("t", t).param("o", outlet).param("ids", pg(categories)).query(Integer.class).single();
  }
  @Override public boolean nameTaken(UUID t, UUID outlet, String name, UUID except) {
    return !db.sql("SELECT 1 FROM menu_times WHERE tenant_id=:t AND outlet_id=:o AND lower(name)=lower(:n) AND (CAST(:x AS uuid) IS NULL OR id <> CAST(:x AS uuid))").param("t", t).param("o", outlet).param("n", name).param("x", except).query().listOfRows().isEmpty();
  }
  @Override public List<Stored> windows(UUID t, UUID outlet) { return db.sql(SELECT + "WHERE m.tenant_id=:t AND m.outlet_id=:o ORDER BY m.start_time, lower(m.name), m.id").param("t", t).param("o", outlet).query(JdbcMenuTimeRepository::stored).list(); }
  @Override public Optional<Stored> window(UUID t, UUID id) { return db.sql(SELECT + "WHERE m.tenant_id=:t AND m.id=:i").param("t", t).param("i", id).query(JdbcMenuTimeRepository::stored).optional(); }
  @Override public UUID insert(UUID t, UUID outlet, Window w) {
    return db.sql("INSERT INTO menu_times (tenant_id, outlet_id, name, weekdays, start_time, end_time, category_ids, active) VALUES (:t,:o,:n,CAST(:wd AS smallint[]),:st,:en,CAST(:ci AS uuid[]),:a) RETURNING id")
        .param("t", t).param("o", outlet).param("n", w.name()).param("wd", pg(new TreeSet<>(w.weekdays()))).param("st", w.start()).param("en", w.end()).param("ci", pg(new TreeSet<>(w.categoryIds()))).param("a", w.active()).query(UUID.class).single();
  }
  @Override public void update(UUID t, UUID id, Window w) {
    db.sql("UPDATE menu_times SET name=:n, weekdays=CAST(:wd AS smallint[]), start_time=:st, end_time=:en, category_ids=CAST(:ci AS uuid[]), active=:a, updated_at=now() WHERE id=:i AND tenant_id=:t")
        .param("i", id).param("t", t).param("n", w.name()).param("wd", pg(new TreeSet<>(w.weekdays()))).param("st", w.start()).param("en", w.end()).param("ci", pg(new TreeSet<>(w.categoryIds()))).param("a", w.active()).update();
  }
  @Override public void delete(UUID t, UUID id) { db.sql("DELETE FROM menu_times WHERE id=:i AND tenant_id=:t").param("i", id).param("t", t).update(); }
  @Override public Optional<String> categoryName(UUID t, UUID outlet, UUID category) { return db.sql("SELECT name FROM menu_categories WHERE id=:c AND tenant_id=:t AND outlet_id=:o").param("c", category).param("t", t).param("o", outlet).query(String.class).optional(); }
  @Override public void bumpMenuVersion(UUID t, UUID outlet) {
    db.sql("INSERT INTO outlet_menu_versions (outlet_id, tenant_id) VALUES (:o,:t) ON CONFLICT (outlet_id) DO UPDATE SET version = outlet_menu_versions.version + 1, updated_at = now()").param("o", outlet).param("t", t).update();
  }
}
