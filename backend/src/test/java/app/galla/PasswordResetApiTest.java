package app.galla;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import app.galla.notify.EmailSender;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/** Forgotten password: a code is emailed, then exchanged for a new password. Same answer for unknown addresses, limited tries, one use per code. */
@Import(PasswordResetApiTest.Fake.class)
class PasswordResetApiTest extends TenantApiBase {
  record Mail(String to, String subject, String body) {}
  static class Recorder implements EmailSender {
    final List<Mail> sent = new CopyOnWriteArrayList<>(); volatile boolean fail;
    @Override public void send(String to, String subject, String body) { if (fail) throw new IllegalStateException("smtp down"); sent.add(new Mail(to, subject, body)); }
  }
  @TestConfiguration static class Fake { @Bean @Primary Recorder resetRecorder() { return new Recorder(); } }
  static final Pattern CODE = Pattern.compile("code is (\\d{6})");
  @Autowired Recorder rec;

  @BeforeEach void reset() { rec.sent.clear(); rec.fail = false; jdbc.update("update password_reset_codes set created_at = created_at - interval '2 minutes'"); }

  String emailOf(Acct a) { return jdbc.queryForObject("select email from users where id=?", String.class, a.user()); }
  ResultActions request(String email) throws Exception { return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/auth/password-reset/request").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", email)))); }
  ResultActions confirm(String email, String code, String pw) throws Exception { return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/auth/password-reset/confirm").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", email, "code", code, "newPassword", pw)))); }
  ResultActions login(String email, String pw) throws Exception { return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", email, "password", pw)))); }
  String lastCode() { var m = CODE.matcher(rec.sent.get(rec.sent.size() - 1).body()); assertTrue(m.find(), "mail has a code"); return m.group(1); }

  @Test void forgottenPasswordIsReplacedWithTheEmailedCode() throws Exception {
    var a = register(); var email = emailOf(a);
    request(email).andExpect(status().isAccepted());
    assertEquals(1, rec.sent.size()); assertEquals(email, rec.sent.get(0).to());
    confirm(email, lastCode(), "brand-new-pass-9").andExpect(status().isOk());
    login(email, "brand-new-pass-9").andExpect(status().isOk());
    login(email, PW).andExpect(status().isUnauthorized());
    assertEquals(1, jdbc.queryForObject("select count(*) from audit_logs where user_id=? and action='PASSWORD_RESET'", Integer.class, a.user()));
  }
  @Test void resetEndsOldSessionsAndClearsTheMustChangeFlag() throws Exception {
    var a = register(); var email = emailOf(a);
    jdbc.update("update users set must_change_password=true where id=?", a.user());
    request(email).andExpect(status().isAccepted());
    confirm(email, lastCode(), "brand-new-pass-9").andExpect(status().isOk());
    assertFalse(jdbc.queryForObject("select must_change_password from users where id=?", Boolean.class, a.user()));
    assertEquals(0, jdbc.queryForObject("select count(*) from refresh_tokens where user_id=? and revoked_at is null", Integer.class, a.user()));
  }
  @Test void unknownAddressGetsTheSameAnswerAndNoEmail() throws Exception {
    request("nobody-" + UUID.randomUUID() + "@t.io").andExpect(status().isAccepted());
    assertTrue(rec.sent.isEmpty());
  }
  @Test void wrongCodeIsRefusedAndLocksAfterFiveTries() throws Exception {
    var a = register(); var email = emailOf(a);
    request(email); String good = lastCode(); String bad = good.equals("000000") ? "000001" : "000000";
    for (int i = 0; i < 5; i++) confirm(email, bad, "brand-new-pass-9").andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_CODE"));
    confirm(email, good, "brand-new-pass-9").andExpect(status().isUnauthorized());
    login(email, PW).andExpect(status().isOk());
  }
  @Test void codeWorksOnlyOnce() throws Exception {
    var a = register(); var email = emailOf(a);
    request(email); String c = lastCode();
    confirm(email, c, "brand-new-pass-9").andExpect(status().isOk());
    confirm(email, c, "another-new-pass-9").andExpect(status().isUnauthorized());
  }
  @Test void expiredCodeIsRefused() throws Exception {
    var a = register(); var email = emailOf(a);
    request(email); String c = lastCode();
    jdbc.update("update password_reset_codes set expires_at = now() - interval '1 minute' where user_id=?", a.user());
    confirm(email, c, "brand-new-pass-9").andExpect(status().isUnauthorized());
  }
  @Test void newCodeReplacesTheOldOneAndCannotBeAskedForTwiceInAMinute() throws Exception {
    var a = register(); var email = emailOf(a);
    request(email); String first = lastCode();
    request(email); assertEquals(1, rec.sent.size());   // too soon: no second email
    jdbc.update("update password_reset_codes set created_at = created_at - interval '2 minutes'");
    request(email); assertEquals(2, rec.sent.size());
    String second = lastCode();
    if (!first.equals(second)) confirm(email, first, "brand-new-pass-9").andExpect(status().isUnauthorized());
    confirm(email, second, "brand-new-pass-9").andExpect(status().isOk());
  }
  @Test void sameOrShortPasswordIsRefusedWithoutUsingUpTheCode() throws Exception {
    var a = register(); var email = emailOf(a);
    request(email); String c = lastCode();
    confirm(email, c, "short").andExpect(status().isUnprocessableEntity());
    confirm(email, c, PW).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PASSWORD_UNCHANGED"));
    confirm(email, c, "brand-new-pass-9").andExpect(status().isOk());
  }
  @Test void malformedCodeIsAValidationError() throws Exception {
    var a = register(); confirm(emailOf(a), "12ab", "brand-new-pass-9").andExpect(status().isUnprocessableEntity());
  }
  @Test void emailFailureStillAnswersTheSame() throws Exception {
    var a = register(); rec.fail = true;
    request(emailOf(a)).andExpect(status().isAccepted());
  }
  @Test void disabledAccountGetsNoCode() throws Exception {
    var a = register(); jdbc.update("update users set status='DISABLED' where id=?", a.user());
    request(emailOf(a)).andExpect(status().isAccepted()); assertTrue(rec.sent.isEmpty());
  }
}
