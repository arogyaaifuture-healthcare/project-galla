package app.galla.inventory;

import app.galla.inventory.StockOpsDtos.*;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcTransferRepository implements TransferRepository {
  private final JdbcClient db;
  JdbcTransferRepository(JdbcClient db) { this.db = db; }
  private static Instant ts(ResultSet r, String c) throws SQLException { var t = r.getTimestamp(c); return t == null ? null : t.toInstant(); }

  @Override public void insert(UUID id, UUID t, UUID from, UUID to, String number, String note, UUID by) {
    db.sql("INSERT INTO stock_transfers(id,tenant_id,from_outlet_id,to_outlet_id,transfer_number,status,note,created_by) VALUES (:id,:t,:f,:o,:n,'DRAFT',:note,:by)")
        .param("id", id).param("t", t).param("f", from).param("o", to).param("n", number).param("note", note, java.sql.Types.VARCHAR).param("by", by).update();
  }
  @Override public void insertLine(UUID transfer, UUID item, BigDecimal qty) {
    db.sql("INSERT INTO stock_transfer_lines(transfer_id, stock_item_id, qty_sent_base) VALUES (:t,:i,:q)").param("t", transfer).param("i", item).param("q", qty).update();
  }
  @Override public Optional<Head> head(UUID t, UUID id, boolean lock) {
    return db.sql("SELECT id, from_outlet_id, to_outlet_id, transfer_number, status, note FROM stock_transfers WHERE id=:id AND tenant_id=:t" + (lock ? " FOR UPDATE" : "")).param("id", id).param("t", t)
        .query((r, n) -> new Head(r.getObject(1, UUID.class), r.getObject(2, UUID.class), r.getObject(3, UUID.class), r.getString(4), r.getString(5), r.getString(6))).optional();
  }
  @Override public XferView view(UUID t, UUID id) {
    return db.sql("""
        SELECT s.id, s.transfer_number, s.status, s.from_outlet_id, f.name, s.to_outlet_id, o.name, s.note, s.created_at, s.sent_at, s.received_at
        FROM stock_transfers s JOIN outlets f ON f.id=s.from_outlet_id JOIN outlets o ON o.id=s.to_outlet_id WHERE s.id=:id AND s.tenant_id=:t""").param("id", id).param("t", t)
        .query((r, n) -> new XferView(r.getObject(1, UUID.class), r.getString(2), r.getString(3), r.getObject(4, UUID.class), r.getString(5), r.getObject(6, UUID.class), r.getString(7), r.getString(8),
            ts(r, "created_at"), ts(r, "sent_at"), ts(r, "received_at"), lines(id))).single();
  }
  @Override public List<XferLineView> lines(UUID transfer) {
    return db.sql("""
        SELECT l.stock_item_id, i.name, i.base_unit_code, l.qty_sent_base, l.unit_cost_sent, l.qty_received_base, round(l.qty_sent_base * coalesce(l.unit_cost_sent, 0), 2), l.shortfall_reason
        FROM stock_transfer_lines l JOIN stock_items i ON i.id=l.stock_item_id WHERE l.transfer_id=:id ORDER BY lower(i.name)""").param("id", transfer)
        .query((r, n) -> new XferLineView(r.getObject(1, UUID.class), r.getString(2), r.getString(3), r.getBigDecimal(4), r.getBigDecimal(5), r.getBigDecimal(6), r.getBigDecimal(7), r.getString(8))).list();
  }
  @Override public List<XferRow> list(UUID t, UUID outlet, int limit) {
    return db.sql("""
        SELECT s.id, s.transfer_number, s.status, s.from_outlet_id, f.name, s.to_outlet_id, o.name, (SELECT count(*) FROM stock_transfer_lines l WHERE l.transfer_id=s.id), s.created_at, s.sent_at, s.received_at
        FROM stock_transfers s JOIN outlets f ON f.id=s.from_outlet_id JOIN outlets o ON o.id=s.to_outlet_id
        WHERE s.tenant_id=:t AND (s.from_outlet_id=:o OR s.to_outlet_id=:o) ORDER BY s.created_at DESC LIMIT :l""").param("t", t).param("o", outlet).param("l", limit)
        .query((r, n) -> new XferRow(r.getObject(1, UUID.class), r.getString(2), r.getString(3), r.getObject(4, UUID.class), r.getString(5), r.getObject(6, UUID.class), r.getString(7), r.getInt(8),
            ts(r, "created_at"), ts(r, "sent_at"), ts(r, "received_at"))).list();
  }
  @Override public void markSent(UUID id, UUID by, Instant at) { db.sql("UPDATE stock_transfers SET status='IN_TRANSIT', sent_by=:b, sent_at=:a WHERE id=:id").param("b", by).param("a", Timestamp.from(at)).param("id", id).update(); }
  @Override public void setSentCost(UUID transfer, UUID item, BigDecimal cost) { db.sql("UPDATE stock_transfer_lines SET unit_cost_sent=:c WHERE transfer_id=:t AND stock_item_id=:i").param("c", cost).param("t", transfer).param("i", item).update(); }
  @Override public void markReceived(UUID id, UUID by, Instant at) { db.sql("UPDATE stock_transfers SET status='RECEIVED', received_by=:b, received_at=:a WHERE id=:id").param("b", by).param("a", Timestamp.from(at)).param("id", id).update(); }
  @Override public void setReceived(UUID transfer, UUID item, BigDecimal qty, String reason) { db.sql("UPDATE stock_transfer_lines SET qty_received_base=:q, shortfall_reason=:r WHERE transfer_id=:t AND stock_item_id=:i").param("q", qty).param("r", reason).param("t", transfer).param("i", item).update(); }
  @Override public void markCancelled(UUID id) { db.sql("UPDATE stock_transfers SET status='CANCELLED' WHERE id=:id").param("id", id).update(); }
}
