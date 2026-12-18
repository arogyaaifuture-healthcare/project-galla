package app.galla.inventory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcStockImportRepository implements StockImportRepository {
  private final JdbcClient db;
  JdbcStockImportRepository(JdbcClient db) { this.db = db; }

  @Override public Map<String, UUID> stockItemsByName(UUID t) {
    var m = new HashMap<String, UUID>();
    db.sql("SELECT lower(name), id FROM stock_items WHERE tenant_id=:t").param("t", t).query((r, n) -> { m.put(r.getString(1), r.getObject(2, UUID.class)); return 0; }).list();
    return m;
  }
  @Override public Map<String, List<UUID>> menuItemsByName(UUID t, UUID o) {
    var m = new HashMap<String, List<UUID>>();
    db.sql("SELECT lower(name), id FROM menu_items WHERE tenant_id=:t AND outlet_id=:o AND active").param("t", t).param("o", o)
        .query((r, n) -> { m.computeIfAbsent(r.getString(1), k -> new ArrayList<>()).add(r.getObject(2, UUID.class)); return 0; }).list();
    return m;
  }
}
