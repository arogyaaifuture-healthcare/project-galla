package app.galla.subscription;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
class GuardWebConfig implements WebMvcConfigurer {
  private final SubscriptionGuardInterceptor guard;
  GuardWebConfig(SubscriptionGuardInterceptor guard) { this.guard = guard; }
  @Override public void addInterceptors(InterceptorRegistry r) { r.addInterceptor(guard).addPathPatterns("/api/v1/**"); }
}
