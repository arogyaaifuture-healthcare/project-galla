package app.galla.notify;
/** Port for delivering one plain-text email. Implementations: SMTP (production) and a logging stand-in (development). */
public interface EmailSender {
  void send(String to, String subject, String body);
  /** Sends the styled version: HTML for mail apps, with the plain text as the fallback part. Senders that cannot do HTML just send the text. */
  default void sendRich(String to, String subject, String text, String html) { send(to, subject, text); }
}
