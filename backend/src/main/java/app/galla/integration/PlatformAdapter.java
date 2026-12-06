package app.galla.integration;
import java.util.Map;

/**
 * The only place that knows one platform's wire format. Everything else in Galla works with {@link InboundOrder}, {@link ExternalStatus} and {@link OutboundCall}.
 * An adapter is chosen by the account's {@code provider} code. It never touches the database.
 */
public interface PlatformAdapter {
  /** The provider code this adapter serves (lower case), for example the value stored in {@code integration_accounts.provider}. */
  String provider();
  /**
   * Checks the signature over the raw body and turns it into a Galla event. Header names arrive in lower case.
   * @throws WebhookRejectedException when the signature is wrong or the body cannot be understood
   */
  WebhookEvent parse(String rawBody, Map<String, String> headers, String webhookSecret);
  /**
   * Sends one outbound action. Must have its own network timeout.
   * @throws PlatformException when the platform refused or could not be reached
   */
  void send(OutboundCall call, String credentials);
}
