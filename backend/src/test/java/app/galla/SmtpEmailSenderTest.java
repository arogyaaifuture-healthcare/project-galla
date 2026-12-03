package app.galla;
import static org.junit.jupiter.api.Assertions.*;
import app.galla.notify.EmailTemplates;
import app.galla.notify.SmtpEmailSender;
import com.icegreen.greenmail.junit5.GreenMailExtension;
import com.icegreen.greenmail.util.ServerSetupTest;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.mail.javamail.JavaMailSenderImpl;

/** Talks to a real (in-process) SMTP server, so the wire protocol, headers and encoding are exercised, not just our own code. */
class SmtpEmailSenderTest {
  @RegisterExtension static GreenMailExtension smtp = new GreenMailExtension(ServerSetupTest.SMTP.dynamicPort());

  private SmtpEmailSender sender() {
    var impl = new JavaMailSenderImpl(); impl.setHost("127.0.0.1"); impl.setPort(smtp.getSmtp().getPort()); impl.setDefaultEncoding("UTF-8");
    return new SmtpEmailSender(impl, "Galla <no-reply@galla.test>");
  }
  @Test void deliversSubjectBodyAndAddresses() throws Exception {
    var r = EmailTemplates.render("PAYMENT_CONFIRMED", Map.of("restaurant", "Spice Hub", "amount", "500.00", "invoice", "GL-INV-000001", "date", "1 Jan 2027", "url", "https://app.galla.test"));
    sender().send("owner@spice.test", r.subject(), r.body());
    var got = smtp.getReceivedMessages(); assertEquals(1, got.length);
    assertEquals("Payment received — thank you", got[0].getSubject());
    assertEquals("owner@spice.test", got[0].getAllRecipients()[0].toString());
    assertTrue(got[0].getFrom()[0].toString().contains("no-reply@galla.test"));
    String body = got[0].getContent().toString();   // decoded (the wire form is quoted-printable)
    assertTrue(body.contains("Spice Hub") && body.contains("₹500.00") && body.contains("GL-INV-000001") && body.contains("https://app.galla.test"), body);
  }
  @Test void aLineBreakInARestaurantNameCannotAddMailHeaders() throws Exception {
    var r = EmailTemplates.render("TRIAL_ENDING", Map.of("restaurant", "Evil\r\nBcc: victim@x.io", "days", "2", "date", "x", "url", "u"));
    assertFalse(r.subject().contains("\n")); assertFalse(r.body().contains("\nBcc:"));
    sender().send("owner@spice.test", r.subject(), r.body());
    assertNull(smtp.getReceivedMessages()[0].getHeader("Bcc"));
  }
  @Test void reportsAFailureInsteadOfPretendingToSend() {
    var impl = new JavaMailSenderImpl(); impl.setHost("127.0.0.1"); impl.setPort(1);   // nothing listens here
    assertThrows(org.springframework.mail.MailException.class, () -> new SmtpEmailSender(impl, "a@b.test").send("x@y.test", "s", "b"));
  }
  @Test void everyTemplateRendersWithItsVariables() {
    var v = Map.of("restaurant", "R", "days", "1", "date", "d", "url", "u", "amount", "1.00", "invoice", "i", "utr", "U", "reason", "r");
    for (String c : new String[] {"TRIAL_ENDING", "TRIAL_ENDED", "RENEWAL_DUE", "PLAN_ENDED", "PAYMENT_CONFIRMED", "PAYMENT_REJECTED"}) { var r = EmailTemplates.render(c, v); assertFalse(r.subject().isBlank(), c); assertFalse(r.body().contains("null"), c); }
    assertEquals("Your Galla free trial ends in 1 day", EmailTemplates.render("TRIAL_ENDING", v).subject());
    assertThrows(IllegalArgumentException.class, () -> EmailTemplates.render("NOPE", v));
  }

  @Test void registrationEmailsShowTheDetailsAndSkipEmptyOnes() {
    var admin = EmailTemplates.render("REGISTRATION_ADMIN_ALERT", Map.of("restaurant", "Spice Hub", "owner", "Asha Rao", "email", "asha@spice.test", "submittedAt", "3 Dec 2026, 15:13 IST", "tenantId", "t-1", "url", "https://app.galla.test"));
    for (String x : new String[] {"Restaurant: Spice Hub", "Owner: Asha Rao", "Email: asha@spice.test", "Submitted on: 3 Dec 2026, 15:13 IST", "Restaurant ID: t-1"}) assertTrue(admin.body().contains(x), x);
    var received = EmailTemplates.render("REGISTRATION_RECEIVED", Map.of("restaurant", "Spice Hub", "owner", "Asha Rao", "email", "asha@spice.test", "submittedAt", "3 Dec 2026, 15:13 IST", "url", "u"));
    assertTrue(received.body().contains("waiting for approval from the Galla team")); assertTrue(received.body().contains("Sign-in email: asha@spice.test"));
    var approved = EmailTemplates.render("REGISTRATION_APPROVED", Map.of("restaurant", "Spice Hub", "trialDays", "30", "note", "Welcome aboard", "decidedAt", "4 Dec 2026, 10:00 IST", "url", "u"));
    assertTrue(approved.body().contains("Message from the Galla team: Welcome aboard")); assertTrue(approved.body().contains("free trial of 30 days")); assertTrue(approved.body().contains("Approved on 4 Dec 2026"));
    var noNote = EmailTemplates.render("REGISTRATION_APPROVED", Map.of("restaurant", "Spice Hub", "trialDays", "0", "url", "u"));
    assertFalse(noNote.body().contains("Message from the Galla team")); assertTrue(noNote.body().contains("Subscription page"));
    var rejected = EmailTemplates.render("REGISTRATION_REJECTED", Map.of("restaurant", "Spice Hub", "reason", "GST number could not be checked", "decidedAt", "4 Dec 2026, 10:00 IST", "url", "u"));
    assertTrue(rejected.body().contains("Reason: GST number could not be checked")); assertTrue(rejected.body().contains("Spice Hub"));
    assertFalse(EmailTemplates.render("REGISTRATION_ADMIN_ALERT", Map.of("restaurant", "R", "owner", "O", "email", "e@x.io", "url", "u")).body().contains("Submitted on:"), "no empty label");
  }
}
