package app.galla.menu;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcMenuPhotoRepository implements MenuPhotoRepository {
  private final JdbcClient db;
  JdbcMenuPhotoRepository(JdbcClient db) { this.db = db; }

  @Override public boolean itemExists(UUID t, UUID item) {
    return db.sql("SELECT count(*) FROM menu_items WHERE id=:i AND tenant_id=:t").param("i", item).param("t", t).query(Integer.class).single() > 0;
  }
  @Override public void save(UUID t, UUID item, String type, byte[] data) {
    db.sql("""
        INSERT INTO menu_item_photos(item_id, tenant_id, content_type, data) VALUES (:i,:t,:c,:d)
        ON CONFLICT (item_id) DO UPDATE SET content_type=EXCLUDED.content_type, data=EXCLUDED.data, updated_at=now()""")
        .param("i", item).param("t", t).param("c", type).param("d", data).update();
  }
  @Override public boolean remove(UUID t, UUID item) {
    return db.sql("DELETE FROM menu_item_photos WHERE item_id=:i AND tenant_id=:t").param("i", item).param("t", t).update() > 0;
  }
  @Override public Optional<Photo> find(UUID item) {
    return db.sql("SELECT content_type, data, extract(epoch from updated_at)::bigint AS v FROM menu_item_photos WHERE item_id=:i").param("i", item)
        .query((r, n) -> new Photo(r.getString("content_type"), r.getBytes("data"), r.getLong("v"))).optional();
  }
  @Override public List<Ref> refs(UUID t, UUID o) {
    return db.sql("""
        SELECT p.item_id, extract(epoch from p.updated_at)::bigint AS v FROM menu_item_photos p JOIN menu_items m ON m.id=p.item_id
        WHERE p.tenant_id=:t AND m.outlet_id=:o""").param("t", t).param("o", o).query((r, n) -> new Ref(r.getObject("item_id", UUID.class), r.getLong("v"))).list();
  }
}
