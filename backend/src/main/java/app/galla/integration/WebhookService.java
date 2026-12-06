package app.galla.integration;
import java.util.Map;
import java.util.UUID;

public interface WebhookService {
  /**
   * Handles a platform's webhook for one integration account. The signature is checked over the raw body before anything is stored.
   * @return a short result word for the platform's logs: RECEIVED, DUPLICATE, or the outcome of a status change
   */
  String handle(String provider, UUID accountId, String rawBody, Map<String, String> headers);
}
