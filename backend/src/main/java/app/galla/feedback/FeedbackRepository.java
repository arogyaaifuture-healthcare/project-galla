package app.galla.feedback;
import app.galla.feedback.FeedbackDtos.*;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
public interface FeedbackRepository {
  /** False when this bill already has an answer. */
  boolean insert(UUID tenant, UUID outlet, UUID bill, int rating, String comment);
  Optional<Integer> ratingOfBill(UUID bill);
  Optional<String> reviewUrl(UUID tenant, UUID outlet);
  void setReviewUrl(UUID tenant, UUID outlet, String url);
  boolean outletBelongsToTenant(UUID tenant, UUID outlet);
  /** Count per star, index 0 is one star. */
  List<Integer> starCounts(UUID tenant, UUID outlet, Instant since);
  List<FeedbackRow> recent(UUID tenant, UUID outlet, Instant since, int limit);
}
