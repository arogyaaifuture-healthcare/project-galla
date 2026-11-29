package app.galla.subscription;

import app.galla.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/** Enforces {@link RequiresActiveSubscription} on the handler that is about to run. */
@Component
public class SubscriptionGuardInterceptor implements HandlerInterceptor {
  private final SubscriptionService subscriptions;
  public SubscriptionGuardInterceptor(SubscriptionService subscriptions) { this.subscriptions = subscriptions; }

  @Override public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) {
    if (!(handler instanceof HandlerMethod hm) || !hm.hasMethodAnnotation(RequiresActiveSubscription.class)) return true;
    Authentication a = SecurityContextHolder.getContext().getAuthentication();
    if (a == null || !(a.getPrincipal() instanceof Jwt j) || !"TENANT".equals(j.getClaimAsString("typ"))) return true;
    if (!subscriptions.access(UUID.fromString(j.getClaimAsString("tid"))).full())
      throw new ApiException(HttpStatus.PAYMENT_REQUIRED, "SUBSCRIPTION_INACTIVE", "Your free trial or subscription has ended. Please pay to continue.");
    return true;
  }
}
