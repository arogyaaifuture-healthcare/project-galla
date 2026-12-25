package app.galla.help;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The language the home page's demo video should start in. It reads the visitor-location headers that Cloudflare adds
 * (CF-IPCountry, CF-Region, CF-Region-Code) and stores nothing. With no such header it answers null and the browser's own language decides.
 */
@RestController @RequestMapping("/api/v1/public")
public class DemoLanguageController {
  public record DemoLanguageView(String language) {}

  @GetMapping("/demo-language")
  ResponseEntity<DemoLanguageView> demoLanguage(@RequestHeader(value = "CF-IPCountry", required = false) String country,
      @RequestHeader(value = "CF-Region", required = false) String region,
      @RequestHeader(value = "CF-Region-Code", required = false) String regionCode) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new DemoLanguageView(DemoLanguage.forVisitor(country, region, regionCode)));
  }
}
