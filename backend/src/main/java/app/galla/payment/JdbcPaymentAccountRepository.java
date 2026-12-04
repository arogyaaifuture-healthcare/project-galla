package app.galla.payment;
import app.galla.payment.PaymentAccountDtos.View;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcPaymentAccountRepository implements PaymentAccountRepository {
  private static final String COLS = "id, outlet_id, label, vpa, payee_name, qr_mode, is_default, active";
  private static final RowMapper<View> MAP = (r, i) -> new View(r.getObject("id", UUID.class), r.getObject("outlet_id", UUID.class), r.getString("label"), r.getString("vpa"), r.getString("payee_name"),
      r.getString("qr_mode"), r.getBoolean("is_default"), r.getBoolean("active"));
  private final JdbcClient db;
  JdbcPaymentAccountRepository(JdbcClient db) { this.db = db; }

  @Override public boolean outletExists(UUID t, UUID o) { return db.sql("SELECT EXISTS (SELECT 1 FROM outlets WHERE tenant_id = :t AND id = :o)").param("t", t).param("o", o).query(Boolean.class).single(); }
  @Override public List<View> list(UUID t, UUID o) { return db.sql("SELECT " + COLS + " FROM outlet_payment_accounts WHERE tenant_id = :t AND outlet_id = :o ORDER BY active DESC, is_default DESC, created_at").param("t", t).param("o", o).query(MAP).list(); }
  @Override public Optional<View> find(UUID t, UUID id) { return db.sql("SELECT " + COLS + " FROM outlet_payment_accounts WHERE tenant_id = :t AND id = :id").param("t", t).param("id", id).query(MAP).optional(); }
  @Override public int activeCount(UUID t, UUID o) { return db.sql("SELECT count(*) FROM outlet_payment_accounts WHERE tenant_id = :t AND outlet_id = :o AND active").param("t", t).param("o", o).query(Integer.class).single(); }
  @Override public UUID insert(UUID t, UUID o, String label, String vpa, String payee, boolean isDefault) {
    if (isDefault) db.sql("UPDATE outlet_payment_accounts SET is_default = false, updated_at = now() WHERE tenant_id = :t AND outlet_id = :o AND is_default").param("t", t).param("o", o).update();
    return db.sql("INSERT INTO outlet_payment_accounts(tenant_id, outlet_id, label, vpa, payee_name, qr_mode, is_default) VALUES (:t, :o, :l, :v, :p, 'GENERATED', :d) RETURNING id")
        .param("t", t).param("o", o).param("l", label).param("v", vpa).param("p", payee).param("d", isDefault).query(UUID.class).single();
  }
  @Override public void update(UUID t, UUID id, String label, String vpa, String payee, Boolean active) {
    db.sql("UPDATE outlet_payment_accounts SET label = coalesce(:l, label), vpa = coalesce(:v, vpa), payee_name = coalesce(:p, payee_name), active = coalesce(CAST(:a AS boolean), active), updated_at = now() WHERE tenant_id = :t AND id = :id")
        .param("l", label).param("v", vpa).param("p", payee).param("a", active).param("t", t).param("id", id).update();
  }
  @Override public void makeDefault(UUID t, UUID o, UUID id) {
    db.sql("UPDATE outlet_payment_accounts SET is_default = false, updated_at = now() WHERE tenant_id = :t AND outlet_id = :o AND is_default AND id <> :id").param("t", t).param("o", o).param("id", id).update();
    db.sql("UPDATE outlet_payment_accounts SET is_default = true, updated_at = now() WHERE tenant_id = :t AND id = :id").param("t", t).param("id", id).update();
  }
  @Override public void deactivate(UUID t, UUID id) { db.sql("UPDATE outlet_payment_accounts SET active = false, is_default = false, updated_at = now() WHERE tenant_id = :t AND id = :id").param("t", t).param("id", id).update(); }
}
