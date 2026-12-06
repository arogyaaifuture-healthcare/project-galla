package app.galla.integration;

/** A webhook that must not be acted on: either the signature does not match, or the body cannot be understood. */
public class WebhookRejectedException extends RuntimeException {
  private final boolean badSignature;
  public WebhookRejectedException(boolean badSignature, String message) { super(message); this.badSignature = badSignature; }
  public boolean badSignature() { return badSignature; }
}
