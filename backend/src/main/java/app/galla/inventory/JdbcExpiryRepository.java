package app.galla.inventory;

import app.galla.inventory.ExpiryDtos.Lot;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcExpiryRepository implements ExpiryRepository {
  private final JdbcClient db;
  JdbcExpiryRepository(JdbcClient db) { this.db = db; }

  @Override public UUID add(UUID t, UUID o, UUID item, BigDecimal qty, LocalDate on, String note, UUID user) {
    return db.sql("""
        INSERT INTO stock_expiry_lots(tenant_id, outlet_id, stock_item_id, quantity, expires_on, note, created_by)
        SELECT :t, :o, i.id, :q, :d, :n, :u FROM stock_items i WHERE i.id=:i AND i.tenant_id=:t RETURNING id""")
        .param("t", t).param("o", o).param("i", item).param("q", qty).param("d", on).param("n", note).param("u", user)
        .query(UUID.class).optional().orElse(null);
  }
  @Override public List<Lot> open(UUID t, UUID o) {
    return db.sql("""
        SELECT l.id, l.stock_item_id, i.name, i.base_unit_code, l.quantity, l.expires_on, l.note,
               (l.expires_on - (now() AT TIME ZONE ou.timezone)::date) AS days_left
        FROM stock_expiry_lots l JOIN stock_items i ON i.id=l.stock_item_id JOIN outlets ou ON ou.id=l.outlet_id
        WHERE l.tenant_id=:t AND l.outlet_id=:o AND l.status='ACTIVE' ORDER BY l.expires_on, i.name LIMIT 500""")
        .param("t", t).param("o", o).query((r, n) -> {
          int d = r.getInt("days_left");
          return new Lot(r.getObject("id", UUID.class), r.getObject("stock_item_id", UUID.class), r.getString("name"), r.getString("base_unit_code"),
              r.getBigDecimal("quantity"), r.getObject("expires_on", LocalDate.class), d, d < 0 ? "EXPIRED" : d == 0 ? "TODAY" : d <= 3 ? "SOON" : "OK", r.getString("note"));
        }).list();
  }
  @Override public boolean close(UUID t, UUID id, String outcome) {
    return db.sql("UPDATE stock_expiry_lots SET status=:s, closed_at=now() WHERE id=:id AND tenant_id=:t AND status='ACTIVE'")
        .param("s", outcome).param("id", id).param("t", t).update() > 0;
  }
  @Override public boolean outletExists(UUID t, UUID o) {
    return db.sql("SELECT count(*) FROM outlets WHERE id=:o AND tenant_id=:t").param("o", o).param("t", t).query(Integer.class).single() > 0;
  }
}
