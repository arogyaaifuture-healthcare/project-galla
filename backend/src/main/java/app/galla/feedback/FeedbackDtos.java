package app.galla.feedback;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
public final class FeedbackDtos {
  private FeedbackDtos() {}
  public record GiveFeedback(@Min(1) @Max(5) int rating, @Size(max = 1000) String comment) {}
  /** What the customer's page needs: whether they already answered, and the review link only when it is a happy answer. */
  public record PublicFeedback(boolean given, Integer rating, String reviewUrl) {}
  public record FeedbackRow(UUID id, String billNumber, int rating, String comment, Instant createdAt) {}
  public record FeedbackReport(int count, String average, List<Integer> stars, List<FeedbackRow> recent, String reviewUrl) {}
  public record ReviewLinkIn(@Size(max = 500) String url) {}
  public record ReviewLink(String url) {}
}
