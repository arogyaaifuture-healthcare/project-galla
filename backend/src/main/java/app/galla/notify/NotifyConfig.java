package app.galla.notify;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration @EnableScheduling
class NotifyConfig {
  /** Real delivery whenever an SMTP server is configured (SPRING_MAIL_HOST, SPRING_MAIL_USERNAME, SPRING_MAIL_PASSWORD, ...). */
  @Bean @ConditionalOnProperty("spring.mail.host")
  EmailSender smtpEmailSender(JavaMailSender mail, @Value("${galla.mail.from}") String from, @Value("${galla.mail.reply-to:support@galla.org.in}") String replyTo) { return new SmtpEmailSender(mail, from, replyTo); }

  /** Without SMTP settings nothing leaves the machine: the message is only logged, and the outbox row is still marked sent. Never use in production. */
  @Bean @ConditionalOnMissingBean(EmailSender.class)
  EmailSender loggingEmailSender(@Value("${galla.mail.log-body:false}") boolean logBody) {
    var log = LoggerFactory.getLogger("galla.mail");
    // log-body is for local development and automated tests only: it prints the whole message, including sign-in codes
    return (to, subject, body) -> { if (logBody) log.warn("EMAIL NOT SENT (no SMTP configured) to={} subject={}\n{}", to, subject, body); else log.warn("EMAIL NOT SENT (no SMTP configured) to={} subject={}", to, subject); };
  }
}
