package app.galla;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
/** One shared PostgreSQL 16 container for all integration tests (started once per JVM). */
abstract class IntegrationBase {
  static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:16");
  static { PG.start(); }
  @DynamicPropertySource static void props(DynamicPropertyRegistry r) {
    r.add("spring.datasource.url", PG::getJdbcUrl); r.add("spring.datasource.username", PG::getUsername); r.add("spring.datasource.password", PG::getPassword);
    // every distinct Spring test context stays cached for the whole run and holds its own pool; a small pool keeps many contexts under PostgreSQL's 100-connection limit
    r.add("spring.datasource.hikari.maximum-pool-size", () -> "5"); r.add("spring.datasource.hikari.minimum-idle", () -> "1");
    r.add("galla.jwt.secret", () -> "test-secret-test-secret-test-secret-123456");
    r.add("galla.jwt.platform-secret", () -> "platform-secret-platform-secret-654321");
    r.add("springdoc.api-docs.enabled", () -> "true");
    r.add("galla.jobs.enabled", () -> "false");
    r.add("galla.registration.requires-approval", () -> "false");   // most tests register and use the restaurant at once; ApprovalFlowTest turns approval on through the platform setting
    r.add("galla.totp.key", () -> "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=");
    r.add("galla.bootstrap.admin-email", () -> "root@galla.test");
    r.add("galla.bootstrap.admin-password", () -> "super-admin-pass-1");
  }
}
