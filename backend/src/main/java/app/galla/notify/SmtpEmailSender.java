package app.galla.notify;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
public class SmtpEmailSender implements EmailSender {
  private final JavaMailSender mail; private final String from; private final String replyTo;
  public SmtpEmailSender(JavaMailSender mail, String from) { this(mail, from, null); }
  /** {@code replyTo} (optional) is where a person's reply goes when the From address is a no-reply mailbox, for example support@galla.org.in. */
  public SmtpEmailSender(JavaMailSender mail, String from, String replyTo) { this.mail = mail; this.from = from; this.replyTo = replyTo == null || replyTo.isBlank() ? null : replyTo.trim(); }
  @Override public void send(String to, String subject, String body) {
    var m = new SimpleMailMessage(); m.setFrom(from); if (replyTo != null) m.setReplyTo(replyTo); m.setTo(to); m.setSubject(subject); m.setText(body);
    mail.send(m);
  }
  @Override public void sendRich(String to, String subject, String text, String html) {
    try {
      var m = mail.createMimeMessage(); var h = new MimeMessageHelper(m, true, "UTF-8");
      h.setFrom(from); if (replyTo != null) h.setReplyTo(replyTo); h.setTo(to); h.setSubject(subject); h.setText(text, html);      // text/plain + text/html alternatives
      mail.send(m);
    } catch (jakarta.mail.MessagingException e) { throw new org.springframework.mail.MailPreparationException(e); }
  }
}
