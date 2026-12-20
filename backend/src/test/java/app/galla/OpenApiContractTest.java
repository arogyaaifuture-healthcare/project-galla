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
    Assertions.assertEquals("bearer", live.at("/components/securitySchemes/bearerAuth/scheme").asText(), "the Authorize button needs the bearer scheme");
    Assertions.assertTrue(live.at("/info/description").asText().contains("POST /api/v1/auth/login"), "the intro tells testers how to sign in");
    int operations = 0;
    for (var path : live.path("paths").properties())
      for (var op : path.getValue().properties()) {
        if (!java.util.Set.of("get", "post", "put", "patch", "delete").contains(op.getKey())) continue;
        operations++;
        var where = op.getKey().toUpperCase() + " " + path.getKey();
        Assertions.assertFalse(op.getValue().path("summary").asText().isBlank(), where + " has no summary");
        Assertions.assertEquals(1, op.getValue().path("tags").size(), where + " should be in exactly one group");
        var d = op.getValue().path("description").asText();
        Assertions.assertTrue(d.contains("**Roles:**") || d.contains("**Public:**"), where + " does not say who may call it");
      }
    Assertions.assertTrue(operations > 300, "every operation was checked");
    Assertions.assertEquals(0, live.at("/paths/~1api~1v1~1auth~1login/post/security").size(), "login needs no token");
    String text = mapper.writeValueAsString(mapper.treeToValue(live, Object.class)) + "\n";
    Path file = Path.of("..", "docs", "openapi.json");
    if (Boolean.getBoolean("galla.openapi.write")) { Files.writeString(file, text); return; }
    Assertions.assertTrue(Files.exists(file), "docs/openapi.json is missing: run with -Dgalla.openapi.write=true");
    Assertions.assertEquals(Files.readString(file), text, "docs/openapi.json is out of date: run with -Dgalla.openapi.write=true and commit it");
  }
}
