package app.galla.notify;
/** Port for delivering one plain-text email. Implementations: SMTP (production) and a logging stand-in (development). */
public interface EmailSender { void send(String to, String subject, String body); }
