package app.galla.feedback;
import app.galla.feedback.FeedbackDtos.*;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
@Repository
class JdbcFeedbackRepository implements FeedbackRepository {
  private final JdbcClient db;
  JdbcFeedbackRepository(JdbcClient db) { this.db = db; }
  @Override public boolean insert(UUID t, UUID o, UUID bill, int rating, String comment) {
    return db.sql("INSERT INTO customer_feedback(tenant_id,outlet_id,bill_id,rating,comment) VALUES (:t,:o,:b,:r,NULLIF(:c,'')) ON CONFLICT (bill_id) DO NOTHING")
        .param("t", t).param("o", o).param("b", bill).param("r", rating).param("c", comment == null ? "" : comment.trim()).update() == 1;
  }
  @Override public Optional<Integer> ratingOfBill(UUID bill) { return db.sql("SELECT rating FROM customer_feedback WHERE bill_id=:b").param("b", bill).query(Integer.class).optional(); }
  @Override public Optional<String> reviewUrl(UUID t, UUID o) { return db.sql("SELECT google_review_url FROM outlets WHERE id=:o AND tenant_id=:t AND google_review_url IS NOT NULL").param("o", o).param("t", t).query(String.class).optional(); }
  @Override public void setReviewUrl(UUID t, UUID o, String url) { db.sql("UPDATE outlets SET google_review_url=:u, updated_at=now() WHERE id=:o AND tenant_id=:t").param("u", url).param("o", o).param("t", t).update(); }
  @Override public boolean outletBelongsToTenant(UUID t, UUID o) { return db.sql("SELECT count(*) FROM outlets WHERE id=:o AND tenant_id=:t").param("o", o).param("t", t).query(Integer.class).single() == 1; }
  @Override public List<Integer> starCounts(UUID t, UUID o, Instant since) {
    var out = new ArrayList<Integer>(List.of(0, 0, 0, 0, 0));
    db.sql("SELECT rating, count(*) AS n FROM customer_feedback WHERE tenant_id=:t AND outlet_id=:o AND created_at >= :s GROUP BY rating").param("t", t).param("o", o).param("s", Timestamp.from(since))
        .query((r, i) -> { out.set(r.getInt("rating") - 1, r.getInt("n")); return 0; }).list();
    return out;
  }
  @Override public List<FeedbackRow> recent(UUID t, UUID o, Instant since, int limit) {
    return db.sql("SELECT f.id, b.bill_number, f.rating, f.comment, f.created_at FROM customer_feedback f JOIN bills b ON b.id=f.bill_id WHERE f.tenant_id=:t AND f.outlet_id=:o AND f.created_at >= :s ORDER BY f.created_at DESC LIMIT :l")
        .param("t", t).param("o", o).param("s", Timestamp.from(since)).param("l", limit)
        .query((r, i) -> new FeedbackRow(r.getObject("id", UUID.class), r.getString("bill_number"), r.getInt("rating"), r.getString("comment"), r.getTimestamp("created_at").toInstant())).list();
  }
}
