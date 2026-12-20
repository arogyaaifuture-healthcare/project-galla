package app.galla.apidocs;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The description every tester sees on the API page: how to sign in, who may call what, and what the common answers mean. */
@Configuration
class OpenApiConfig {
  static final String SCHEME = "bearerAuth";
  private static final String INTRO = """
      The Galla restaurant billing API. Every screen of the app uses these endpoints.

      **Signing in.** Call `POST /api/v1/auth/login` with an email, a password and a role (OWNER, MANAGER, CASHIER, CAPTAIN, KITCHEN, RIDER, INVENTORY or ACCOUNTANT). Copy `accessToken` from the answer and press **Authorize**. The token lasts about 15 minutes; `POST /api/v1/auth/refresh` renews it.

      **Who may call.** Each operation says which roles can use it. Calling with the wrong role gives 403. A restaurant is only ever allowed to see its own data: ids that belong to another restaurant answer 404.

      **Subscription.** Operations that change data stop working when the restaurant's subscription has ended (403, code `SUBSCRIPTION_INACTIVE`). Reading and a few account actions keep working.

      **Errors.** Every error is JSON: `{ "code": "...", "message": "..." }`. 401 means not signed in, 403 not allowed, 404 not found, 409 the state does not allow it, 422 the input is wrong (the message says which field), 429 too many requests.

      **Numbers.** Money and quantities are sent and returned as strings (`"125.50"`) so no rounding happens in transit. Dates are `YYYY-MM-DD`, times are ISO-8601 in UTC unless a field says otherwise.

      **Public endpoints** (under `/api/v1/public`) need no sign-in and are rate limited per caller.
      """;

  @Bean OpenAPI gallaOpenApi() {
    return new OpenAPI()
        .info(new Info().title("Galla API").version("1").description(INTRO).contact(new Contact().name("Galla support").email("support@galla.org.in")))
        .servers(List.of(new Server().url("/").description("This server")))
        .components(new Components().addSecuritySchemes(SCHEME, new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT").description("The accessToken from POST /api/v1/auth/login")))
        .addSecurityItem(new SecurityRequirement().addList(SCHEME));
  }

  @Bean OperationCustomizer operationDocs() { return new OperationDocs(); }
}
