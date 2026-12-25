package app.galla;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import app.galla.help.DemoLanguage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

/** The demo video starts in Hindi for Hindi-speaking states and in English elsewhere. */
@SpringBootTest @AutoConfigureMockMvc
class DemoLanguageApiTest extends IntegrationBase {
  @Autowired MockMvc mvc;

  @Test void northIndianStatesGetHindi() {
    assertEquals("hi", DemoLanguage.forVisitor("IN", "Uttar Pradesh", "UP"));
    assertEquals("hi", DemoLanguage.forVisitor("IN", "Delhi", null));
    assertEquals("hi", DemoLanguage.forVisitor("in", null, "HR"));
    assertEquals("hi", DemoLanguage.forVisitor("IN", " HARYANA ", ""));
  }

  @Test void southernStatesAndOtherCountriesGetEnglish() {
    assertEquals("en", DemoLanguage.forVisitor("IN", "Tamil Nadu", "TN"));
    assertEquals("en", DemoLanguage.forVisitor("IN", "Telangana", "TG"));
    assertEquals("en", DemoLanguage.forVisitor("IN", null, null));
    assertEquals("en", DemoLanguage.forVisitor("US", "Texas", "TX"));
    assertEquals("en", DemoLanguage.forVisitor("AE", "Dubai", "DU"));
  }

  @Test void unknownPlaceLeavesItToTheBrowser() {
    assertNull(DemoLanguage.forVisitor(null, null, null));
    assertNull(DemoLanguage.forVisitor("", "", ""));
  }

  @Test void endpointIsPublicAndReadsCloudflareHeaders() throws Exception {
    mvc.perform(get("/api/v1/public/demo-language").header("CF-IPCountry", "IN").header("CF-Region", "Uttar Pradesh").header("CF-Region-Code", "UP"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.language").value("hi")).andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
    mvc.perform(get("/api/v1/public/demo-language").header("CF-IPCountry", "IN").header("CF-Region", "Tamil Nadu"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.language").value("en"));
    mvc.perform(get("/api/v1/public/demo-language")).andExpect(status().isOk()).andExpect(jsonPath("$.language").doesNotExist());
  }
}
