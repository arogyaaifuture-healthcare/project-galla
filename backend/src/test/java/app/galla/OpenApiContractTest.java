package app.galla;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

/** The API description in docs/openapi.json must match the code. If you change an endpoint, run the build with -Dgalla.openapi.write=true and commit the new file; the frontend types are generated from it. */
@SpringBootTest @AutoConfigureMockMvc
class OpenApiContractTest extends IntegrationBase {
  @Autowired MockMvc mvc;
  @Test void committedSpecMatchesTheRunningApi() throws Exception {
    var mapper = new ObjectMapper().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).enable(SerializationFeature.INDENT_OUTPUT);
    JsonNode live = new ObjectMapper().readTree(mvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString());
    Assertions.assertTrue(live.path("paths").size() > 40, "the generated spec lists the API's paths");
    String text = mapper.writeValueAsString(mapper.treeToValue(live, Object.class)) + "\n";
    Path file = Path.of("..", "docs", "openapi.json");
    if (Boolean.getBoolean("galla.openapi.write")) { Files.writeString(file, text); return; }
    Assertions.assertTrue(Files.exists(file), "docs/openapi.json is missing: run with -Dgalla.openapi.write=true");
    Assertions.assertEquals(Files.readString(file), text, "docs/openapi.json is out of date: run with -Dgalla.openapi.write=true and commit it");
  }
}
