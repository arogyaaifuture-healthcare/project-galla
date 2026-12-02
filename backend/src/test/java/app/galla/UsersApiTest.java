package app.galla;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** Staff access lifecycle: disabling a user ends their live session and blocks sign-in; enabling restores it. */
class UsersApiTest extends TenantApiBase {
  @Test void disablingAndReEnablingStaffKillsAndRestoresTheirAccess() throws Exception {
    var a = register(); var cashier = staff(a, "CASHIER");
    String email = jdbc.queryForObject("select email from users where id=?", String.class, cashier.user());
    String loginBody = json(Map.of("email", email, "password", PW, "role", "CASHIER"));
    mvc.perform(MockMvcRequestBuilders.get("/api/v1/outlets").header("Authorization", "Bearer " + cashier.token())).andExpect(status().isOk());
    patch(a, cashier, Map.of("active", false)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DISABLED"));
    mvc.perform(MockMvcRequestBuilders.get("/api/v1/outlets").header("Authorization", "Bearer " + cashier.token())).andExpect(status().isUnauthorized());
    mvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(loginBody)).andExpect(status().isForbidden());
    patch(a, cashier, Map.of("active", true)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
    mvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(loginBody)).andExpect(status().isOk());
  }

  private org.springframework.test.web.servlet.ResultActions patch(Acct owner, Acct target, Object body) throws Exception {
    return mvc.perform(MockMvcRequestBuilders.patch("/api/v1/users/" + target.user()).header("Authorization", "Bearer " + owner.token()).contentType(MediaType.APPLICATION_JSON).content(json(body)));
  }
}
