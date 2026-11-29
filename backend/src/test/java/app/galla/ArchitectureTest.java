package app.galla;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.junit.jupiter.api.Assertions.assertTrue;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The layering rules from the plan, enforced on every build: Controller → Service → Repository port → JDBC adapter. Plain JUnit tests, so they can never silently run zero checks. */
class ArchitectureTest {
  static JavaClasses app;
  @BeforeAll static void load() {
    app = new ClassFileImporter().withImportOption(new ImportOption.DoNotIncludeTests()).importPackages("app.galla");
    assertTrue(app.size() > 100, "imported " + app.size() + " classes; the rules below would pass vacuously");
  }
  @Test void controllersDoNotTouchTheDatabase() {
    noClasses().that().haveSimpleNameEndingWith("Controller").should().dependOnClassesThat().resideInAnyPackage("org.springframework.jdbc..", "java.sql..", "javax.sql..")
        .because("queries live in repositories, never in controllers").check(app);
  }
  @Test void controllersCallServicesNotRepositoriesOrAdapters() {
    noClasses().that().haveSimpleNameEndingWith("Controller").should().dependOnClassesThat().haveSimpleNameEndingWith("Repository")
        .orShould().dependOnClassesThat().haveSimpleNameStartingWith("Jdbc").check(app);
  }
  @Test void servicesDoNotTouchSql() {
    noClasses().that().haveSimpleNameEndingWith("Service").should().dependOnClassesThat().resideInAnyPackage("org.springframework.jdbc..", "java.sql..", "javax.sql..")
        .because("services hold business rules; SQL belongs to the repository adapters").check(app);
  }
  @Test void jdbcAdaptersAreNotPublic() {
    classes().that().haveSimpleNameStartingWith("Jdbc").and().areNotNestedClasses().should().notBePublic()
        .because("only the port (interface) is visible outside its package").check(app);
  }
  @Test void nothingDependsOnControllers() {
    noClasses().that().haveSimpleNameNotEndingWith("Controller").should().dependOnClassesThat().haveSimpleNameEndingWith("Controller").check(app);
  }
  @Test void timeComesFromTheInjectedClock() {
    noClasses().that().resideOutsideOfPackages("app.galla.common..").should().callMethod(java.time.Instant.class, "now").orShould().callMethod(java.time.LocalDate.class, "now").check(app);
  }

  @Test void everyMutatingRestaurantEndpointDeclaresItsSubscriptionBehaviour() {
    var mappings = java.util.List.of(org.springframework.web.bind.annotation.PostMapping.class, org.springframework.web.bind.annotation.PutMapping.class,
        org.springframework.web.bind.annotation.PatchMapping.class, org.springframework.web.bind.annotation.DeleteMapping.class);
    int checked = 0;
    for (var m : mappings) {
      var rule = com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods().that().areDeclaredInClassesThat().haveSimpleNameEndingWith("Controller")
          .and().areDeclaredInClassesThat().resideOutsideOfPackage("app.galla.platform..").and().areAnnotatedWith(m)
          .should().beAnnotatedWith(app.galla.subscription.RequiresActiveSubscription.class).orShould().beAnnotatedWith(app.galla.subscription.AllowedWhenInactive.class)
          .because("a lapsed subscription must block data changes unless the endpoint is explicitly allowed (plan 18.4)").allowEmptyShould(true);
      rule.check(app);
      checked += (int) app.stream().filter(c -> c.getSimpleName().endsWith("Controller") && !c.getPackageName().startsWith("app.galla.platform")).flatMap(c -> c.getMethods().stream()).filter(x -> x.isAnnotatedWith(m)).count();
    }
    assertTrue(checked >= 15, "only " + checked + " mutating endpoints were examined; the rule would pass vacuously");
  }
}
