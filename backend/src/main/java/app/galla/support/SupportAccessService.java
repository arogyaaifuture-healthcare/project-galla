package app.galla.support;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.subscription.SubscriptionService;
import app.galla.user.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** A restaurant owner can let Galla support look at the account for a limited time. Support sees a read-only summary, never password hashes or tokens, and every look is written to the restaurant's own activity log. */
@Service
public class SupportAccessService {
  private final SupportAccessRepository grants; private final UserRepository users; private final SubscriptionService subscriptions; private final app.galla.menu.MenuRepository menu;
  private final AuditLog audit; private final Clock clock;
  SupportAccessService(SupportAccessRepository grants, UserRepository users, SubscriptionService subscriptions, app.galla.menu.MenuRepository menu, AuditLog audit, Clock clock) {
    this.grants = grants; this.users = users; this.subscriptions = subscriptions; this.menu = menu; this.audit = audit; this.clock = clock;
  }

  @Transactional public SupportAccessRepository.Grant grant(UUID tenantId, UUID userId, int hours) {
    if (hours < 1 || hours > 168) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "Choose between 1 hour and 7 days");
    Instant exp = clock.instant().plus(Duration.ofHours(hours));
    UUID id = grants.create(tenantId, userId, exp);
    audit.record(AuditEvent.tenantUser(tenantId, userId, "SUPPORT_ACCESS_GRANTED", "support_access", id, Map.of("hours", hours)));
    return grants.active(tenantId, clock.instant()).stream().filter(g -> g.id().equals(id)).findFirst().orElseThrow();
  }
  @Transactional(readOnly = true) public List<SupportAccessRepository.Grant> list(UUID tenantId) { return grants.active(tenantId, clock.instant()); }
  @Transactional public void revoke(UUID tenantId, UUID userId, UUID grantId) {
    if (!grants.revoke(tenantId, grantId, clock.instant())) throw ApiException.notFound("Support access");
    audit.record(AuditEvent.tenantUser(tenantId, userId, "SUPPORT_ACCESS_REVOKED", "support_access", grantId, Map.of()));
  }

  // ---- platform side
  @Transactional(readOnly = true) public List<SupportAccessRepository.TenantGrant> tenantsAllowingAccess() { return grants.tenantsAllowing(clock.instant()); }

  /** Read-only summary of one restaurant. Refused unless the owner has an active grant. */
  @Transactional public Map<String, Object> view(UUID platformUserId, UUID tenantId) {
    if (!grants.hasActive(tenantId, clock.instant())) throw new ApiException(HttpStatus.FORBIDDEN, "NO_SUPPORT_GRANT", "This restaurant has not given support access (or it has expired).");
    audit.record(AuditEvent.platformUser(tenantId, platformUserId, "SUPPORT_VIEWED", "tenant", tenantId, Map.of(), null));
    var m = new LinkedHashMap<String, Object>();
    m.put("subscription", subscriptions.view(tenantId));
    m.put("outlets", menu.outlets(tenantId));
    m.put("staff", users.list(tenantId));
    m.put("activity", audit.recent(tenantId, 50, null));
    return m;
  }
}
