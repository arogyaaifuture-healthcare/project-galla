package app.galla.feedback;
import app.galla.feedback.FeedbackDtos.*;
import java.util.UUID;
public interface FeedbackService {
  PublicFeedback forCustomer(String token);
  PublicFeedback give(String token, GiveFeedback in);
  FeedbackReport report(UUID tenant, UUID outlet, int days);
  ReviewLink setReviewLink(UUID tenant, UUID user, UUID outlet, String url);
}
