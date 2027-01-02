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
  @Test void repliesGoToTheSupportAddressWhileTheMailComesFromNoReply() throws Exception {
    var impl = new JavaMailSenderImpl(); impl.setHost("127.0.0.1"); impl.setPort(smtp.getSmtp().getPort()); impl.setDefaultEncoding("UTF-8");
    var s = new SmtpEmailSender(impl, "Galla <no-reply@galla.test>", "support@galla.test");
    s.send("a@x.test", "plain", "body"); s.sendRich("b@x.test", "rich", "text", "<p>html</p>");
    for (var m : smtp.getReceivedMessages()) { assertTrue(m.getFrom()[0].toString().contains("no-reply@galla.test")); assertEquals("support@galla.test", m.getReplyTo()[0].toString()); }
    assertEquals(2, smtp.getReceivedMessages().length);
  }
  @Test void theNewAdminAndAccountNoticesRender() {
    var v = new java.util.HashMap<String, String>(Map.of("restaurant", "Spice Hub", "url", "https://app.galla.test", "invoice", "GL-INV-000009", "amount", "500.00", "utr", "UTR123", "submittedAt", "now", "number", "GL-TKT-000001", "subject", "Printer", "priority", "HIGH", "category", "BUG"));
    v.putAll(Map.of("event", "new", "reason", "Unpaid", "decidedAt", "now"));
    var claim = EmailTemplates.render("PAYMENT_CLAIM_ADMIN_ALERT", v);
    for (String x : new String[] {"Restaurant: Spice Hub", "Invoice: GL-INV-000009", "Amount: ₹500.00", "UPI reference (UTR): UTR123"}) assertTrue(claim.body().contains(x), x);
    assertTrue(EmailTemplates.render("TICKET_ADMIN_ALERT", v).subject().startsWith("New support ticket GL-TKT-000001"));
    assertTrue(EmailTemplates.render("TICKET_ADMIN_ALERT", Map.of("restaurant", "R", "url", "u", "event", "reply", "number", "N1")).subject().startsWith("New reply on ticket N1"));
    assertTrue(EmailTemplates.render("TICKET_REPLIED", v).body().contains("GL-TKT-000001"));
    assertTrue(EmailTemplates.render("RESTAURANT_SUSPENDED", v).body().contains("Reason: Unpaid"));
    assertEquals("Your Galla account is active again", EmailTemplates.render("RESTAURANT_REACTIVATED", v).subject());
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

  @Test void richEmailCarriesBothTextAndBrandedHtml() throws Exception {
    var r = EmailTemplates.signInCode("Nitin <b>Kumar</b>", "123456", 10);
    sender().sendRich("boss@galla.test", r.subject(), r.body(), r.html());
    var msg = smtp.getReceivedMessages()[0];
    assertEquals("Your Galla sign-in code", msg.getSubject());
    assertTrue(msg.getContent() instanceof jakarta.mail.Multipart, "text + html alternatives");
    String all = com.icegreen.greenmail.util.GreenMailUtil.getBody(msg);
    assertTrue(all.contains("text/plain") || msg.getContentType().contains("multipart"), all);
    var mp = (jakarta.mail.Multipart) msg.getContent(); StringBuilder text = new StringBuilder(), html = new StringBuilder();
    collect(mp, text, html);
    assertTrue(text.toString().contains("123456")); assertTrue(html.toString().contains("123456"));
    assertTrue(html.toString().contains("Restaurant billing, made for India"), "branded header");
    assertFalse(html.toString().contains("<b>Kumar</b>"), "a name is escaped, never injected as markup");
    assertTrue(html.toString().contains("&lt;b&gt;Kumar&lt;/b&gt;"));
  }
  private static void collect(jakarta.mail.Multipart mp, StringBuilder text, StringBuilder html) throws Exception {
    for (int i = 0; i < mp.getCount(); i++) {
      var part = mp.getBodyPart(i); Object c = part.getContent();
      if (c instanceof jakarta.mail.Multipart inner) collect(inner, text, html);
      else if (part.isMimeType("text/plain")) text.append(c); else if (part.isMimeType("text/html")) html.append(c);
    }
  }
  @Test void everyTemplateHasHtmlThatEscapesValuesAndOnlyLinksToWebAddresses() {
    var evil = EmailTemplates.render("TRIAL_ENDING", Map.of("restaurant", "<script>alert(1)</script>", "days", "2", "date", "x", "url", "javascript:alert(1)"));
    assertFalse(evil.html().contains("<script>")); assertFalse(evil.html().contains("javascript:alert"), "unsafe link is not turned into a button");
    var ok = EmailTemplates.render("TRIAL_ENDING", Map.of("restaurant", "Spice Hub", "days", "2", "date", "1 Jan", "url", "https://app.galla.test"));
    assertTrue(ok.html().contains("href=\"https://app.galla.test\"")); assertTrue(ok.html().contains("Open Galla"));
    assertTrue(ok.html().contains("Your Galla free trial ends in 2 days"));
  }
}
