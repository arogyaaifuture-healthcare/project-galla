package app.galla.help;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcHelpRepository implements HelpRepository {
  private static final ObjectMapper JSON = new ObjectMapper();
  private final JdbcClient db;
  JdbcHelpRepository(JdbcClient db) { this.db = db; }

  private static String json(Object o) { try { return JSON.writeValueAsString(o); } catch (JsonProcessingException e) { throw new IllegalStateException(e); } }
  private static Map<String, String> ctx(String j) {
    try { return j == null ? Map.of() : JSON.readValue(j, new TypeReference<Map<String, String>>() {}); } catch (JsonProcessingException e) { return Map.of(); }
  }
  private static Instant at(java.sql.ResultSet r, String c) throws java.sql.SQLException { Timestamp t = r.getTimestamp(c); return t == null ? null : t.toInstant(); }

  private static final String TICKET_SQL = """
      SELECT k.id, k.ticket_number, k.tenant_id, t.name AS restaurant, k.subject, k.category, k.priority, k.status, k.assigned_to, k.created_by, u.full_name AS created_by_name,
             (SELECT m.body FROM support_ticket_messages m WHERE m.ticket_id=k.id ORDER BY m.created_at, m.id LIMIT 1) AS description,
             k.context::text AS context, k.created_at, k.updated_at
      FROM support_tickets k JOIN tenants t ON t.id=k.tenant_id JOIN users u ON u.id=k.created_by""";
  private static final RowMapper<Ticket> TICKET = (r, i) -> new Ticket(r.getObject("id", UUID.class), r.getString("ticket_number"), r.getObject("tenant_id", UUID.class), r.getString("restaurant"),
      r.getString("subject"), r.getString("category"), r.getString("priority"), r.getString("status"), r.getObject("assigned_to", UUID.class), r.getObject("created_by", UUID.class),
      r.getString("created_by_name"), r.getString("description"), ctx(r.getString("context")), at(r, "created_at"), at(r, "updated_at"));

  @Override public void addFeedback(UUID t, UUID u, int rating, String category, String message, String context, boolean showPublicly) {
    db.sql("INSERT INTO feedback(tenant_id,user_id,rating,category,message,context,show_publicly) VALUES (:t,:u,:r,:c,:m,:x,:p)")
        .param("t", t).param("u", u).param("r", rating).param("c", category).param("m", message).param("x", context).param("p", showPublicly).update();
  }
  @Override public boolean hasAnyFeedback(UUID t) {
    return db.sql("SELECT count(*) FROM feedback WHERE tenant_id=:t").param("t", t).query(Integer.class).single() > 0;
  }
  @Override public boolean tenantCreatedBefore(UUID t, Instant cutoff) {
    return db.sql("SELECT count(*) FROM tenants WHERE id=:t AND created_at < :c").param("t", t).param("c", Timestamp.from(cutoff)).query(Integer.class).single() > 0;
  }
  @Override public List<PublicReview> approvedReviews(int limit) {
    return db.sql("SELECT t.name AS restaurant, f.rating, f.message FROM feedback f JOIN tenants t ON t.id=f.tenant_id WHERE f.show_publicly AND f.approved AND f.rating >= 4 AND f.message IS NOT NULL AND length(trim(f.message)) > 0 ORDER BY f.created_at DESC LIMIT :l")
        .param("l", limit).query((r, i) -> new PublicReview(r.getString("restaurant"), r.getInt("rating"), r.getString("message"))).list();
  }
  @Override public java.util.Optional<UUID> setReviewApproved(UUID id, boolean approved) {
    return db.sql("UPDATE feedback SET approved=:a WHERE id=:id AND show_publicly RETURNING tenant_id").param("a", approved).param("id", id).query(UUID.class).optional();
  }
  @Override public boolean hasFeedbackContext(UUID t, String context) {
    return db.sql("SELECT count(*) FROM feedback WHERE tenant_id=:t AND context=:x").param("t", t).param("x", context).query(Integer.class).single() > 0;
  }
  @Override public Ticket createTicket(UUID t, UUID u, String number, String subject, String category, String priority, String description, Map<String, String> context) {
    UUID id = db.sql("INSERT INTO support_tickets(tenant_id,ticket_number,created_by,subject,category,priority,context) VALUES (:t,:n,:u,:s,:c,:p,CAST(:x AS jsonb)) RETURNING id")
        .param("t", t).param("n", number).param("u", u).param("s", subject).param("c", category).param("p", priority).param("x", json(context)).query(UUID.class).single();
    addMessage(id, t, "TENANT_USER", u, description, false);
    return find(id).orElseThrow();
  }
  @Override public int ticketsCreatedSince(UUID t, Instant since) {
    return db.sql("SELECT count(*) FROM support_tickets WHERE tenant_id=:t AND created_at >= :s").param("t", t).param("s", Timestamp.from(since)).query(Integer.class).single();
  }
  @Override public Optional<Ticket> find(UUID id) { return db.sql(TICKET_SQL + " WHERE k.id=:id").param("id", id).query(TICKET).optional(); }
  @Override public List<Ticket> forTenant(UUID t, UUID only) {
    return db.sql(TICKET_SQL + " WHERE k.tenant_id=:t AND (CAST(:o AS uuid) IS NULL OR k.created_by=:o) ORDER BY k.updated_at DESC LIMIT 200").param("t", t).param("o", only).query(TICKET).list();
  }
  @Override public List<Ticket> inbox(String status, String priority, UUID tenantId, UUID assignee, int limit) {
    return db.sql(TICKET_SQL + """
         WHERE (CAST(:s AS text) IS NULL OR k.status=:s) AND (CAST(:p AS text) IS NULL OR k.priority=:p) AND (CAST(:t AS uuid) IS NULL OR k.tenant_id=:t)
          AND (CAST(:a AS uuid) IS NULL OR k.assigned_to=:a)
        ORDER BY CASE k.priority WHEN 'URGENT' THEN 0 WHEN 'HIGH' THEN 1 WHEN 'NORMAL' THEN 2 ELSE 3 END, k.updated_at DESC LIMIT :l""")
        .param("s", status).param("p", priority).param("t", tenantId).param("a", assignee).param("l", limit).query(TICKET).list();
  }
  @Override public List<Message> messages(UUID ticketId, boolean includeInternal) {
    return db.sql("""
        SELECT m.id, m.author_type, m.body, m.internal_note, m.created_at,
               CASE m.author_type WHEN 'TENANT_USER' THEN (SELECT full_name FROM users WHERE id=m.author_id) ELSE (SELECT full_name FROM platform_users WHERE id=m.author_id) END AS author_name
        FROM support_ticket_messages m WHERE m.ticket_id=:t AND (:i OR NOT m.internal_note) ORDER BY m.created_at, m.id""").param("t", ticketId).param("i", includeInternal)
        .query((r, i) -> new Message(r.getObject("id", UUID.class), r.getString("author_type"), r.getString("author_name"), r.getString("body"), r.getBoolean("internal_note"), at(r, "created_at"))).list();
  }
  @Override public void addMessage(UUID ticketId, UUID tenantId, String authorType, UUID authorId, String body, boolean internal) {
    db.sql("INSERT INTO support_ticket_messages(ticket_id,tenant_id,author_type,author_id,body,internal_note) VALUES (:k,:t,:a,:u,:b,:i)")
        .param("k", ticketId).param("t", tenantId).param("a", authorType).param("u", authorId).param("b", body).param("i", internal).update();
    db.sql("UPDATE support_tickets SET updated_at=now() WHERE id=:id").param("id", ticketId).update();
  }
  @Override public void setStatus(UUID id, String status) {
    db.sql("UPDATE support_tickets SET status=:s, updated_at=now(), version=version+1, resolved_at=CASE WHEN :s IN ('RESOLVED','CLOSED') THEN coalesce(resolved_at, now()) ELSE NULL END WHERE id=:id").param("s", status).param("id", id).update();
  }
  @Override public void assign(UUID id, UUID platformUser) {
    db.sql("UPDATE support_tickets SET assigned_to=:a, updated_at=now(), version=version+1 WHERE id=:id").param("a", platformUser).param("id", id).update();
  }
  @Override public List<FeedbackRow> recentFeedback(UUID tenantId, int limit) {
    return db.sql("SELECT f.id, f.tenant_id, t.name AS restaurant, f.rating, f.category, f.message, f.context, f.created_at, f.show_publicly, f.approved FROM feedback f JOIN tenants t ON t.id=f.tenant_id WHERE (CAST(:t AS uuid) IS NULL OR f.tenant_id=:t) ORDER BY f.created_at DESC LIMIT :l")
        .param("t", tenantId).param("l", limit)
        .query((r, i) -> new FeedbackRow(r.getObject("id", UUID.class), r.getString("restaurant"), r.getObject("tenant_id", UUID.class), r.getInt("rating"), r.getString("category"), r.getString("message"), r.getString("context"), at(r, "created_at"), r.getBoolean("show_publicly"), r.getBoolean("approved"))).list();
  }
  @Override public Double averageRatingSince(Instant since) {
    return db.sql("SELECT avg(rating)::float8 FROM feedback WHERE created_at >= :s").param("s", Timestamp.from(since)).query(Double.class).optional().orElse(null);
  }
  @Override public Map<String, Integer> feedbackCountsByCategory(Instant since) {
    var out = new LinkedHashMap<String, Integer>();
    db.sql("SELECT category, count(*) AS n FROM feedback WHERE created_at >= :s GROUP BY category ORDER BY category").param("s", Timestamp.from(since)).query().listOfRows()
        .forEach(r -> out.put((String) r.get("category"), ((Number) r.get("n")).intValue()));
    return out;
  }
  @Override public int openTicketCount() { return db.sql("SELECT count(*) FROM support_tickets WHERE status IN ('OPEN','IN_PROGRESS','WAITING_CUSTOMER')").query(Integer.class).single(); }
}
