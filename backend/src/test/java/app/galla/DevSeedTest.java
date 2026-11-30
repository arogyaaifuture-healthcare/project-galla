package app.galla;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("local")
class DevSeedTest extends IntegrationBase {
  @Autowired MockMvc mvc; @Autowired ObjectMapper om; @Autowired JdbcTemplate jdbc; @Autowired List<ApplicationRunner> runners;

  @Test void seedsADemoRestaurantOnceAndTheOwnerCanSignIn() throws Exception {
    ApplicationArguments args = new DefaultApplicationArguments();
    for (var r : runners) if (r.getClass().getSimpleName().equals("DevSeed")) r.run(args); // second run must be a no-op
    Assertions.assertEquals(1, jdbc.queryForObject("select count(*) from users where email='owner@demo.galla.local'", Integer.class));
    var login = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsString(Map.of("email", "owner@demo.galla.local", "password", "demo-password-1"))))
        .andExpect(status().isOk()).andReturn();
    var j = om.readTree(login.getResponse().getContentAsString());
    String outlet = jdbc.queryForObject("select id::text from outlets where tenant_id=?::uuid", String.class, j.at("/user/tenantId").asText());
    mvc.perform(get("/api/v1/menu/items").param("outletId", outlet).header("Authorization", "Bearer " + j.get("accessToken").asText()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(9));
  }
}
