package app.galla;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
@SpringBootApplication
public class GallaApplication {
  /** Environments: local (default when nothing is chosen), stage, prod. Choose with SPRING_PROFILES_ACTIVE. */
  public static void main(String[] a) {
    var app = new SpringApplication(GallaApplication.class);
    if (System.getenv("SPRING_PROFILES_ACTIVE") == null && System.getProperty("spring.profiles.active") == null) app.setAdditionalProfiles("local");
    app.run(a);
  }
}
