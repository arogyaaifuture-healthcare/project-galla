package app.galla.help;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Port for feedback and support tickets (plan section 19). */
public interface HelpRepository {
  record Ticket(UUID id, String number, UUID tenantId, String restaurant, String subject, String category, String priority, String status, UUID assignedTo, UUID createdBy,
      String createdByName, String description, Map<String, String> context, Instant createdAt, Instant updatedAt) {}
  record Message(UUID id, String authorType, String authorName, String body, boolean internal, Instant createdAt) {}

  void addFeedback(UUID tenantId, UUID userId, int rating, String category, String message, String context, boolean showPublicly);
  boolean hasAnyFeedback(UUID tenantId);
  /** True when the restaurant signed up before the given moment. */
  boolean tenantCreatedBefore(UUID tenantId, Instant cutoff);
  /** What the home page may show: only reviews the restaurant allowed and platform staff approved. */
  record PublicReview(String restaurant, int rating, String message) {}
  List<PublicReview> approvedReviews(int limit);
  /** Approves or hides a review that the restaurant allowed to be public; returns its restaurant, or empty if there is no such public-allowed review. */
  java.util.Optional<UUID> setReviewApproved(UUID feedbackId, boolean approved);
  boolean hasFeedbackContext(UUID tenantId, String context);

  /** Creates the ticket and its first message (the description). */
  Ticket createTicket(UUID tenantId, UUID userId, String number, String subject, String category, String priority, String description, Map<String, String> context);
  int ticketsCreatedSince(UUID tenantId, Instant since);
  Optional<Ticket> find(UUID id);
  List<Ticket> forTenant(UUID tenantId, UUID onlyCreatedBy);
  /** Platform inbox; every filter is optional. */
  List<Ticket> inbox(String status, String priority, UUID tenantId, UUID assignee, int limit);
  List<Message> messages(UUID ticketId, boolean includeInternal);
  void addMessage(UUID ticketId, UUID tenantId, String authorType, UUID authorId, String body, boolean internal);
  void setStatus(UUID ticketId, String status);
  void assign(UUID ticketId, UUID platformUserOrNull);

  // ---- platform feedback page and dashboard
  record FeedbackRow(UUID id, String restaurant, UUID tenantId, int rating, String category, String message, String context, Instant createdAt, boolean showPublicly, boolean approved) {}
  List<FeedbackRow> recentFeedback(UUID tenantId, int limit);
  /** Average rating over the last 30 days, or null if there is none. */
  Double averageRatingSince(Instant since);
  Map<String, Integer> feedbackCountsByCategory(Instant since);
  int openTicketCount();
}
