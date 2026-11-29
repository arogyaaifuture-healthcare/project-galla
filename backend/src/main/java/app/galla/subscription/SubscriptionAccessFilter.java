package app.galla.subscription;
import app.galla.security.SecurityConfig;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * After the trial (and grace days) a restaurant that has not paid can only open the subscription page.
 * Mode LOCKED (default) blocks everything else; READ_ONLY still lets it view data (GET). Registered only inside the security chain.
 */
@Component
public class SubscriptionAccessFilter extends OncePerRequestFilter {
  private final SubscriptionService subscriptions; private final app.galla.user.UserRepository users;
  public SubscriptionAccessFilter(SubscriptionService subscriptions, app.galla.user.UserRepository users) { this.subscriptions = subscriptions; this.users = users; }

  @Override protected boolean shouldNotFilterAsyncDispatch() { return true; }
  /** Spring Boot would also register a @Component filter with the servlet container; the security chain is the only place it must run. */
  @org.springframework.context.annotation.Bean
  static org.springframework.boot.web.servlet.FilterRegistrationBean<SubscriptionAccessFilter> noServletRegistration(SubscriptionAccessFilter f) {
    var r = new org.springframework.boot.web.servlet.FilterRegistrationBean<>(f); r.setEnabled(false); return r;
  }

  @Override protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
    Authentication a = SecurityContextHolder.getContext().getAuthentication();
    if (a != null && a.getPrincipal() instanceof Jwt j && "TENANT".equals(j.getClaimAsString("typ"))) {
      // a user disabled by the owner (or a deactivated restaurant) loses access at once, not when the 15-minute token expires
      var gate = users.gate(UUID.fromString(j.getSubject()));
      if (!gate.active()) { SecurityConfig.json(res, 401, "UNAUTHENTICATED", "Please sign in again"); return; }
      String path = req.getRequestURI();
      if (gate.mustChangePassword() && !(path.startsWith("/api/v1/auth/") || path.equals("/api/v1/me"))) { SecurityConfig.json(res, 403, "PASSWORD_CHANGE_REQUIRED", "Please set a new password to continue"); return; }
      boolean alwaysAllowed = path.startsWith("/api/v1/subscription") || path.equals("/api/v1/me") || path.startsWith("/api/v1/auth/") || path.startsWith("/api/v1/tickets") || path.startsWith("/api/v1/feedback") || path.startsWith("/api/v1/support-access");
      if (!alwaysAllowed) {
        var access = subscriptions.access(UUID.fromString(j.getClaimAsString("tid")));
        if (!access.full()) {
          // READ_ONLY_SETTLE: everything passes the filter, @RequiresActiveSubscription endpoints are then refused by SubscriptionGuardInterceptor
          if (!access.readOnlyAllowed()) { SecurityConfig.json(res, 402, "SUBSCRIPTION_INACTIVE", "Your free trial or subscription has ended. Please pay to continue."); return; }
        } else if ("PAST_DUE".equals(access.effective())) res.setHeader("X-Subscription-Warning", "PAST_DUE");
      }
    }
    chain.doFilter(req, res);
  }
}
