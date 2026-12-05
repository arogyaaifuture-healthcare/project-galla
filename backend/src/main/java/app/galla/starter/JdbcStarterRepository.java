package app.galla.starter;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcStarterRepository implements StarterRepository {
  private final JdbcClient db;
  JdbcStarterRepository(JdbcClient db) { this.db = db; }

  @Override public boolean outletBelongsToTenant(UUID t, UUID o) { return !db.sql("SELECT 1 FROM outlets WHERE id=:o AND tenant_id=:t").param("o", o).param("t", t).query().listOfRows().isEmpty(); }
  @Override public Optional<UUID> categoryByName(UUID t, UUID o, String name) {
    return db.sql("SELECT id FROM menu_categories WHERE tenant_id=:t AND outlet_id=:o AND lower(name)=lower(:n)").param("t", t).param("o", o).param("n", name).query(UUID.class).optional();
  }
  @Override public UUID createCategory(UUID t, UUID o, String name, int sort) {
    return db.sql("INSERT INTO menu_categories(tenant_id,outlet_id,name,sort_order) VALUES (:t,:o,:n,:s) RETURNING id").param("t", t).param("o", o).param("n", name).param("s", sort).query(UUID.class).single();
  }
  @Override public boolean itemExists(UUID t, UUID o, UUID cat, String name) {
    return !db.sql("SELECT 1 FROM menu_items WHERE tenant_id=:t AND outlet_id=:o AND category_id=:c AND active AND lower(name)=lower(:n)").param("t", t).param("o", o).param("c", cat).param("n", name).query().listOfRows().isEmpty();
  }
  @Override public UUID insertItem(UUID t, UUID o, UUID cat, String name, String description, BigDecimal price, String foodType, int sort) {
    return db.sql("INSERT INTO menu_items(tenant_id,outlet_id,category_id,name,description,base_price,food_type,sort_order) VALUES (:t,:o,:c,:n,:d,:p,:f,:s) RETURNING id")
        .param("t", t).param("o", o).param("c", cat).param("n", name).param("d", description).param("p", price).param("f", foodType).param("s", sort).query(UUID.class).single();
  }
  @Override public void insertVariant(UUID t, UUID item, String name, BigDecimal price, int sort) {
    db.sql("INSERT INTO item_variants(tenant_id,menu_item_id,name,price,sort_order) VALUES (:t,:i,:n,:p,:s)").param("t", t).param("i", item).param("n", name).param("p", price).param("s", sort).update();
  }
}
