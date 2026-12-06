package app.galla.integration;
import app.galla.integration.MappingDtos.MappingView;
import app.galla.integration.MappingDtos.NeededView;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcMappingRepository implements MappingRepository {
  private static final String SELECT = "SELECT m.id, m.integration_account_id, m.external_item_id, m.external_variant_id, m.external_name, m.status, m.menu_item_id, i.name AS item_name, m.item_variant_id, v.name AS variant_name "
      + "FROM external_item_mappings m LEFT JOIN menu_items i ON i.id = m.menu_item_id LEFT JOIN item_variants v ON v.id = m.item_variant_id ";
  private final JdbcClient db;
  JdbcMappingRepository(JdbcClient db) { this.db = db; }

  private static MappingView view(ResultSet r, int i) throws SQLException {
    return new MappingView(r.getObject("id", UUID.class), r.getObject("integration_account_id", UUID.class), r.getString("external_item_id"), r.getString("external_variant_id"), r.getString("external_name"),
        r.getString("status"), r.getObject("menu_item_id", UUID.class), r.getString("item_name"), r.getObject("item_variant_id", UUID.class), r.getString("variant_name"));
  }
  @Override public Optional<UUID> accountOutlet(UUID t, UUID accountId) {
    return db.sql("SELECT outlet_id FROM integration_accounts WHERE id=:a AND tenant_id=:t").param("a", accountId).param("t", t).query(UUID.class).optional();
  }
  @Override public boolean menuItemExists(UUID t, UUID outletId, UUID menuItemId) {
    return !db.sql("SELECT 1 FROM menu_items WHERE id=:i AND tenant_id=:t AND outlet_id=:o").param("i", menuItemId).param("t", t).param("o", outletId).query().listOfRows().isEmpty();
  }
  @Override public boolean variantBelongs(UUID t, UUID menuItemId, UUID variantId) {
    return !db.sql("SELECT 1 FROM item_variants WHERE id=:v AND menu_item_id=:i AND tenant_id=:t").param("v", variantId).param("i", menuItemId).param("t", t).query().listOfRows().isEmpty();
  }
  @Override public UUID upsert(UUID t, UUID accountId, String itemId, String variantKey, String name, String status, UUID menuItemId, UUID variantId, UUID by) {
    return db.sql("INSERT INTO external_item_mappings (tenant_id, integration_account_id, external_item_id, external_variant_id, external_name, status, menu_item_id, item_variant_id, created_by) "
        + "VALUES (:t,:a,:i,:vk,:n,:s,:m,:v,:by) ON CONFLICT (integration_account_id, external_item_id, external_variant_id) DO UPDATE SET status=EXCLUDED.status, menu_item_id=EXCLUDED.menu_item_id, "
        + "item_variant_id=EXCLUDED.item_variant_id, external_name=COALESCE(EXCLUDED.external_name, external_item_mappings.external_name) RETURNING id")
        .param("t", t).param("a", accountId).param("i", itemId).param("vk", variantKey).param("n", name).param("s", status).param("m", menuItemId).param("v", variantId).param("by", by).query(UUID.class).single();
  }
  @Override public Optional<MappingView> find(UUID t, UUID id) {
    return db.sql(SELECT + "WHERE m.tenant_id=:t AND m.id=:i").param("t", t).param("i", id).query(JdbcMappingRepository::view).optional();
  }
  @Override public List<MappingView> list(UUID t, UUID accountId) {
    return db.sql(SELECT + "WHERE m.tenant_id=:t AND m.integration_account_id=:a ORDER BY lower(coalesce(m.external_name, m.external_item_id)), m.external_variant_id").param("t", t).param("a", accountId).query(JdbcMappingRepository::view).list();
  }
  @Override public void delete(UUID t, UUID id) { db.sql("DELETE FROM external_item_mappings WHERE tenant_id=:t AND id=:i").param("t", t).param("i", id).update(); }
  @Override public List<NeededView> needed(UUID t, UUID accountId) {
    return db.sql("SELECT l->>'externalItemId' AS item_id, COALESCE(l->>'externalVariantId', '') AS variant_id, min(l->>'name') AS name, count(DISTINCT o.id)::int AS orders, "
        + "(array_agg(o.external_order_id ORDER BY o.received_at))[1] AS first_order "
        + "FROM external_orders o CROSS JOIN LATERAL jsonb_array_elements(o.payload->'lines') l "
        + "WHERE o.tenant_id=:t AND o.integration_account_id=:a AND o.status IN ('RECEIVED','NEEDS_MAPPING','MAPPED') "
        + "AND NOT EXISTS (SELECT 1 FROM external_item_mappings m WHERE m.integration_account_id = o.integration_account_id AND m.external_item_id = l->>'externalItemId' "
        + "AND m.external_variant_id = COALESCE(l->>'externalVariantId', '')) GROUP BY 1, 2 ORDER BY orders DESC, name")
        .param("t", t).param("a", accountId).query((r, i) -> new NeededView(r.getString("item_id"), r.getString("variant_id"), r.getString("name"), r.getInt("orders"), r.getString("first_order"))).list();
  }
}
