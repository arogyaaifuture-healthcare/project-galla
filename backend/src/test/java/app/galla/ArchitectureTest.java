package app.galla;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** The layering rules from the plan, enforced on every build: Controller → Service → Repository port → JDBC adapter. */
@AnalyzeClasses(packages = "app.galla", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {
  @ArchTest static final ArchRule controllersDoNotTouchTheDatabase = noClasses().that().haveSimpleNameEndingWith("Controller")
      .should().dependOnClassesThat().resideInAnyPackage("org.springframework.jdbc..", "java.sql..", "javax.sql..")
      .because("queries live in repositories, never in controllers");
  @ArchTest static final ArchRule controllersDoNotUseRepositoriesOrAdapters = noClasses().that().haveSimpleNameEndingWith("Controller")
      .should().dependOnClassesThat().haveSimpleNameEndingWith("Repository").orShould().dependOnClassesThat().haveSimpleNameStartingWith("Jdbc")
      .because("controllers call services (the service interface), which call repository ports");
  @ArchTest static final ArchRule servicesDoNotTouchSql = noClasses().that().haveSimpleNameEndingWith("Service")
      .should().dependOnClassesThat().resideInAnyPackage("org.springframework.jdbc..", "java.sql..", "javax.sql..")
      .because("services hold business rules; SQL belongs to the repository adapters");
  @ArchTest static final ArchRule jdbcAdaptersAreHiddenBehindTheirPorts = classes().that().haveSimpleNameStartingWith("Jdbc")
      .should().notBePublic().because("nothing outside the package may depend on a concrete adapter, only on the port");
  @ArchTest static final ArchRule nothingDependsOnControllers = noClasses().that().haveSimpleNameNotEndingWith("Controller")
      .should().dependOnClassesThat().haveSimpleNameEndingWith("Controller").because("the web layer is the outermost layer");
  @ArchTest static final ArchRule domainDoesNotUseTheClockDirectly = noClasses().that().resideOutsideOfPackages("app.galla.common..")
      .should().callMethod(java.time.Instant.class, "now").orShould().callMethod(java.time.LocalDate.class, "now")
      .because("time comes from the injected Clock so it can be tested");
}
