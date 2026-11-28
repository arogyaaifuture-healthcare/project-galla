package app.galla;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import app.galla.platform.PlatformUserRepository;
import app.galla.platform.Totp;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest @AutoConfigureMockMvc
class TwoFactorApiTest extends IntegrationBase {
  @Autowired MockMvc mvc; @Autowired ObjectMapper om; @Autowired JdbcTemplate jdbc; @Autowired PlatformUserRepository users; @Autowired PasswordEncoder encoder;
  static final String PW = "platform-pass-12345"; static final AtomicInteger N = new AtomicInteger();

  String json(Object o) throws Exception { return om.writeValueAsString(o); }
  JsonNode body(MvcResult r) throws Exception { return om.readTree(r.getResponse().getContentAsString()); }
  String newAdmin() { String e = "tf" + N.incrementAndGet() + "@galla.test"; users.create(e, "TF Admin", encoder.encode(PW), "SUPER_ADMIN"); return e; }
  MvcResult login(String email, String pw, int expected) throws Exception {
    return mvc.perform(post("/api/v1/platform/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", email, "password", pw)))).andExpect(status().is(expected)).andReturn();
  }
  MvcResult second(String challenge, String code, int expected) throws Exception {
    return mvc.perform(post("/api/v1/platform/auth/2fa").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("challenge", challenge, "code", code)))).andExpect(status().is(expected)).andReturn();
  }
  static String nowStepCode(String secret, int plus) { return Totp.code(secret, Totp.stepAt(Instant.now().getEpochSecond()) + plus); }
  record Enrolled(String email, String auth, String secret, java.util.List<String> recovery) {}
  Enrolled enrol() throws Exception {
    String email = newAdmin(); String auth = "Bearer " + body(login(email, PW, 200)).get("accessToken").asText();
    String secret = body(mvc.perform(post("/api/v1/platform/2fa/setup").header("Authorization", auth)).andExpect(status().isOk()).andReturn()).get("secret").asText();
    var res = body(mvc.perform(post("/api/v1/platform/2fa/enable").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("code", nowStepCode(secret, 0))))).andExpect(status().isOk()).andReturn());
    var codes = new java.util.ArrayList<String>(); res.get("recoveryCodes").forEach(n -> codes.add(n.asText()));
    return new Enrolled(email, auth, secret, codes);
  }

  @Test void signingInNeedsTheAppCodeOnceTwoFactorIsOn() throws Exception {
    var e = enrol();
    Assertions.assertEquals(8, e.recovery().size());
    var step1 = body(login(e.email(), PW, 200));
    Assertions.assertTrue(step1.get("twoFactorRequired").asBoolean()); Assertions.assertTrue(step1.get("accessToken").isNull());
    String challenge = step1.get("challenge").asText();
    second(challenge, "000000", 401);
    String code = nowStepCode(e.secret(), 1);
    var ok = body(second(challenge, code, 200)); String tok = "Bearer " + ok.get("accessToken").asText();
    mvc.perform(get("/api/v1/platform/me").header("Authorization", tok)).andExpect(status().isOk());
    second(challenge, code, 401);                                                        // the same code cannot be used twice
  }
  @Test void theChallengeIsNotAnAccessToken() throws Exception {
    var e = enrol(); String challenge = body(login(e.email(), PW, 200)).get("challenge").asText();
    mvc.perform(get("/api/v1/platform/me").header("Authorization", "Bearer " + challenge)).andExpect(status().isUnauthorized());
    second(challenge + "x", "123456", 401); second("garbage", "123456", 401);
  }
  @Test void recoveryCodesWorkExactlyOnce() throws Exception {
    var e = enrol(); String rc = e.recovery().get(0);
    second(body(login(e.email(), PW, 200)).get("challenge").asText(), rc, 200);
    second(body(login(e.email(), PW, 200)).get("challenge").asText(), rc, 401);
    second(body(login(e.email(), PW, 200)).get("challenge").asText(), e.recovery().get(1).toLowerCase(), 200);   // case-insensitive
  }
  @Test void wrongCodesLockTheAccount() throws Exception {
    var e = enrol(); String challenge = body(login(e.email(), PW, 200)).get("challenge").asText();
    for (int i = 0; i < 5; i++) second(challenge, "000000", 401);
    second(challenge, nowStepCode(e.secret(), 1), 423);
    login(e.email(), PW, 423);
  }
  @Test void enablingNeedsTheRightCodeAndTheSeedIsStoredEncrypted() throws Exception {
    String email = newAdmin(); String auth = "Bearer " + body(login(email, PW, 200)).get("accessToken").asText();
    mvc.perform(post("/api/v1/platform/2fa/enable").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("code", "123456")))).andExpect(status().isConflict()); // not started
    var setup = body(mvc.perform(post("/api/v1/platform/2fa/setup").header("Authorization", auth)).andExpect(status().isOk()).andReturn());
    Assertions.assertTrue(setup.get("otpauthUri").asText().startsWith("otpauth://totp/Galla:"));
    String stored = jdbc.queryForObject("select totp_secret_encrypted from platform_users where lower(email)=lower(?)", String.class, email);
    Assertions.assertFalse(stored.contains(setup.get("secret").asText())); Assertions.assertNotEquals(setup.get("secret").asText(), stored);
    mvc.perform(post("/api/v1/platform/2fa/enable").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("code", "000000")))).andExpect(status().isUnprocessableEntity());
    Assertions.assertFalse(body(login(email, PW, 200)).get("twoFactorRequired").asBoolean());   // setup alone does not turn it on
  }
  @Test void turningItOffNeedsPasswordAndCode() throws Exception {
    var e = enrol();
    mvc.perform(post("/api/v1/platform/2fa/disable").header("Authorization", e.auth()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("password", "wrong-password-1", "code", nowStepCode(e.secret(), 1))))).andExpect(status().isUnprocessableEntity());
    mvc.perform(post("/api/v1/platform/2fa/disable").header("Authorization", e.auth()).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("password", PW, "code", nowStepCode(e.secret(), 1))))).andExpect(status().isOk());
    Assertions.assertFalse(body(login(e.email(), PW, 200)).get("twoFactorRequired").asBoolean());
    mvc.perform(get("/api/v1/platform/2fa").header("Authorization", e.auth())).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false)).andExpect(jsonPath("$.available").value(true));
    Assertions.assertEquals(0, jdbc.queryForObject("select count(*) from platform_recovery_codes where platform_user_id=(select id from platform_users where lower(email)=lower(?))", Integer.class, e.email()));
  }
  @Test void restaurantTokensCannotTouchTwoFactor() throws Exception {
    var r = mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(json(Map.of("restaurantName", "R", "ownerName", "O", "email", "tfr" + N.incrementAndGet() + "@x.io", "password", "correct-horse-1")))).andExpect(status().isOk()).andReturn();
    String tok = "Bearer " + body(r).get("accessToken").asText();
    mvc.perform(post("/api/v1/platform/2fa/setup").header("Authorization", tok)).andExpect(status().isForbidden());
    mvc.perform(post("/api/v1/platform/2fa/setup")).andExpect(status().isUnauthorized());
  }
}
