package app.galla;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import app.galla.notify.EmailSender;
import app.galla.platform.PlatformUserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** Super admin / support sign-in with an emailed one-time code, and the super admin created from GALLA_SUPER_ADMIN_EMAIL with no password. */
@SpringBootTest(properties = "galla.bootstrap.super-admin-email=Boss@Galla.Test") @AutoConfigureMockMvc @Import(PlatformOtpTest.Fake.class)
class PlatformOtpTest extends IntegrationBase {
  record Mail(String to, String subject, String body) {}
  static class Recorder implements EmailSender {
    final List<Mail> sent = new CopyOnWriteArrayList<>(); volatile boolean fail;
    @Override public void send(String to, String subject, String body) { if (fail) throw new IllegalStateException("smtp down"); sent.add(new Mail(to, subject, body)); }
  }
  @TestConfiguration static class Fake { @Bean @Primary Recorder otpRecorder() { return new Recorder(); } }
  static final Pattern CODE = Pattern.compile("code is (\\d{6})");
  static final AtomicInteger N = new AtomicInteger();
  static final String BOSS = "boss@galla.test";

  @Autowired MockMvc mvc; @Autowired ObjectMapper om; @Autowired JdbcTemplate jdbc; @Autowired Recorder rec; @Autowired PlatformUserRepository users; @Autowired PasswordEncoder encoder;
  String json(Object o) throws Exception { return om.writeValueAsString(o); }
  JsonNode body(MvcResult r) throws Exception { return om.readTree(r.getResponse().getContentAsString()); }

  @BeforeEach void reset() { rec.sent.clear(); rec.fail = false; jdbc.update("update platform_login_codes set created_at = created_at - interval '2 minutes'"); jdbc.update("update platform_users set locked_until = null, failed_login_attempts = 0"); }
  void request(String email, int expected) throws Exception { mvc.perform(post("/api/v1/platform/auth/otp/request").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", email)))).andExpect(status().is(expected)); }
  MvcResult verify(String email, String code, int expected) throws Exception { return mvc.perform(post("/api/v1/platform/auth/otp/verify").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", email, "code", code)))).andExpect(status().is(expected)).andReturn(); }
  String lastCode() { var m = CODE.matcher(rec.sent.get(rec.sent.size() - 1).body()); assertTrue(m.find(), "mail has a code"); return m.group(1); }
  String newStaff(String role) { String e = "otp" + N.incrementAndGet() + "@galla.test"; users.create(e, "Staff " + N.get(), encoder.encode("some-long-password-1"), role); return e; }

  @Test void superAdminFromTheEmailSettingSignsInWithAnEmailedCode() throws Exception {
    assertEquals("SUPER_ADMIN", users.findByEmail(BOSS).orElseThrow().role());                 // created from the setting, address lower-cased
    request(BOSS, 202);
    assertEquals(1, rec.sent.size()); assertEquals(BOSS, rec.sent.get(0).to());
    var res = body(verify(BOSS, lastCode(), 200));
    assertFalse(res.get("accessToken").isNull()); assertEquals("SUPER_ADMIN", res.get("role").asText());
    mvc.perform(get("/api/v1/platform/me").header("Authorization", "Bearer " + res.get("accessToken").asText())).andExpect(status().isOk());
  }
  @Test void thatAccountHasNoUsablePassword() throws Exception {
    for (String guess : List.of("", "password", "super-admin-pass-1", "boss")) mvc.perform(post("/api/v1/platform/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", BOSS, "password", guess.isEmpty() ? "x" : guess)))).andExpect(status().isUnauthorized());
  }
  @Test void aCodeWorksOnceOnly() throws Exception {
    request(BOSS, 202); String code = lastCode(); verify(BOSS, code, 200); verify(BOSS, code, 401);
  }
  @Test void aWrongCodeIsRefusedAndTheRightOneStillWorks() throws Exception {
    request(BOSS, 202); String code = lastCode(); String wrong = code.equals("000000") ? "111111" : "000000";
    assertEquals("INVALID_CODE", body(verify(BOSS, wrong, 401)).get("code").asText());
    verify(BOSS, code, 200);
  }
  @Test void fiveWrongTriesBurnTheCode() throws Exception {
    request(BOSS, 202); String code = lastCode(); String wrong = code.equals("000000") ? "111111" : "000000";
    for (int i = 0; i < 5; i++) verify(BOSS, wrong, 401);
    verify(BOSS, code, 401);                                                                   // even the right code is dead now
    jdbc.update("update platform_login_codes set created_at = created_at - interval '2 minutes'"); request(BOSS, 202); verify(BOSS, lastCode(), 200);   // a fresh one works
  }
  @Test void anExpiredCodeIsRefused() throws Exception {
    request(BOSS, 202); String code = lastCode();
    jdbc.update("update platform_login_codes set expires_at = now() - interval '1 second' where consumed_at is null");
    verify(BOSS, code, 401);
  }
  @Test void askingAgainRetiresTheEarlierCode() throws Exception {
    request(BOSS, 202); String first = lastCode();
    jdbc.update("update platform_login_codes set created_at = created_at - interval '2 minutes'");
    request(BOSS, 202); String second = lastCode();
    assertEquals(2, rec.sent.size());
    if (!first.equals(second)) verify(BOSS, first, 401);
    verify(BOSS, second, 200);
  }
  @Test void askingTwiceWithinAMinuteSendsOnlyOneEmail() throws Exception {
    request(BOSS, 202); request(BOSS, 202); request(BOSS, 202);
    assertEquals(1, rec.sent.size());
  }
  @Test void unknownAndDisabledAddressesGetTheSameAnswerAndNoEmail() throws Exception {
    request("nobody@galla.test", 202);
    String off = newStaff("SUPPORT"); users.setStatus(users.findByEmail(off).orElseThrow().id(), "DISABLED"); request(off, 202);
    assertEquals(0, rec.sent.size());
    verify("nobody@galla.test", "123456", 401);
  }
  @Test void aDisabledUserCannotUseACodeIssuedBeforeTheyWereDisabled() throws Exception {
    String e = newStaff("SUPPORT"); request(e, 202); String code = lastCode();
    users.setStatus(users.findByEmail(e).orElseThrow().id(), "DISABLED");
    verify(e, code, 403);
  }
  @Test void supportStaffCanUseCodesToo() throws Exception {
    String e = newStaff("SUPPORT"); request(e, 202);
    assertEquals("SUPPORT", body(verify(e, lastCode(), 200)).get("role").asText());
  }
  @Test void aMailProviderOutageStillAnswersTheSameAndNothingLeaks() throws Exception {
    rec.fail = true; request(BOSS, 202); assertEquals(0, rec.sent.size());
  }
  @Test void theCodeIsNotStoredInThePlain() {
    request202(); var hashes = jdbc.queryForList("select code_hash from platform_login_codes", String.class);
    assertFalse(hashes.isEmpty()); String code = lastCode(); for (String h : hashes) { assertNotEquals(code, h); assertEquals(64, h.length()); }
  }
  void request202() { try { request(BOSS, 202); } catch (Exception e) { throw new AssertionError(e); } }
  @Test void malformedInputIsRejectedBeforeAnything() throws Exception {
    request("not-an-email", 400); verify(BOSS, "12345", 400); verify(BOSS, "abcdef", 400);
  }
  @Test void whenTwoFactorIsOnTheCodeIsOnlyTheFirstStep() throws Exception {
    String e = newStaff("SUPER_ADMIN");
    String auth = "Bearer " + body(mvc.perform(post("/api/v1/platform/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", e, "password", "some-long-password-1")))).andExpect(status().isOk()).andReturn()).get("accessToken").asText();
    String secret = body(mvc.perform(post("/api/v1/platform/2fa/setup").header("Authorization", auth)).andExpect(status().isOk()).andReturn()).get("secret").asText();
    mvc.perform(post("/api/v1/platform/2fa/enable").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("code", app.galla.platform.Totp.code(secret, app.galla.platform.Totp.stepAt(java.time.Instant.now().getEpochSecond())))))).andExpect(status().isOk());
    request(e, 202);
    var step = body(verify(e, lastCode(), 200));
    assertTrue(step.get("twoFactorRequired").asBoolean()); assertTrue(step.get("accessToken").isNull()); assertFalse(step.get("challenge").isNull());
  }
  @Test void publicConfigTellsTheEnvironmentWithoutSignIn() throws Exception {
    mvc.perform(get("/api/v1/public/config")).andExpect(status().isOk()).andExpect(jsonPath("$.env").value("local")).andExpect(jsonPath("$.platformOtpLogin").value(true));
  }
}
