package app.galla.integration;

/** A call to a platform failed. {@code retryable} is true for timeouts and server errors, false when the platform refused the request for good. */
public class PlatformException extends RuntimeException {
  private final boolean retryable;
  public PlatformException(String message, boolean retryable) { super(message); this.retryable = retryable; }
  public boolean retryable() { return retryable; }
}
