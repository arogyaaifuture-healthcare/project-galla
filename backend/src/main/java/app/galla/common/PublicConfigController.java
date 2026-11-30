package app.galla.common;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** What the sign-in page needs to know before anyone is signed in: which environment this is (shown as a badge outside production). */
@RestController @RequestMapping("/api/v1/public")
class PublicConfigController {
  private final String env;
  PublicConfigController(@Value("${galla.env:local}") String env) { this.env = env; }
  @GetMapping("/config") Map<String, Object> config() { return Map.of("env", env, "platformOtpLogin", true); }
}
