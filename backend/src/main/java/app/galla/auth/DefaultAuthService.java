package app.galla.auth;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.auth.AuthDtos.*;
import app.galla.common.ApiException;
import app.galla.notify.EmailTemplates;
import app.galla.notify.NotificationService;
import app.galla.security.TokenIssuer;
import app.galla.subscription.RegistrationPolicy;
import app.galla.subscription.SubscriptionService;
import app.galla.tenant.TenantRepository;
import app.galla.user.UserRepository;
import java.time.Clock;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultAuthService implements AuthService {
  private final UserRepository users; private final TenantRepository tenants; private final SubscriptionService subscriptions;
  private final PasswordEncoder encoder; private final TokenIssuer tokens; private final RefreshTokens sessions; private final AuditLog audit; private final Clock clock;
  private final int maxFailed, lockMinutes; private final String dummyHash;
  private final NotificationService notifications; private final RegistrationPolicy registration;

  DefaultAuthService(UserRepository users, TenantRepository tenants, SubscriptionService subscriptions, PasswordEncoder encoder, TokenIssuer tokens, RefreshTokens sessions, AuditLog audit, Clock clock, NotificationService notifications, RegistrationPolicy registration,
      @Value("${galla.auth.max-failed-logins}") int maxFailed, @Value("${galla.auth.lock-minutes}") int lockMinutes) {
    this.users = users; this.tenants = tenants; this.subscriptions = subscriptions; this.encoder = encoder; this.tokens = tokens; this.sessions = sessions; this.audit = audit; this.clock = clock;
    this.maxFailed = maxFailed; this.lockMinutes = lockMinutes; this.notifications = notifications; this.registration = registration;
    this.dummyHash = encoder.encode("not-a-real-password"); // equalises timing for unknown e-mails
  }

  @Override @Transactional
  public RegisterOutcome register(RegisterRequest r, String ua) {
    if (!registration.requiresApproval()) return new RegisterOutcome(registerApproved(r, ua), null);
    String email = r.email().trim().toLowerCase();
    TenantRepository.Created c = create(r, email, "PENDING_APPROVAL");
    audit.record(AuditEvent.tenantUser(c.tenantId(), c.ownerId(), "TENANT_REGISTERED", "tenant", c.tenantId(), Map.of("email", email, "status", "PENDING_APPROVAL")));
    String submitted = EmailTemplates.when(clock.instant());
    notifications.emailOwners(c.tenantId(), "REGISTRATION_RECEIVED", Map.of("owner", r.ownerName().trim(), "email", email, "submittedAt", submitted), "reg-received:" + c.tenantId());
    notifications.emailPlatformAdmins(c.tenantId(), "REGISTRATION_ADMIN_ALERT", Map.of("owner", r.ownerName().trim(), "email", email, "submittedAt", submitted, "tenantId", c.tenantId().toString()), "reg-admin:" + c.tenantId());
    return new RegisterOutcome(null, new PendingRegistration("PENDING_APPROVAL", "Thank you. Your request is with us. We will email " + email + " as soon as your account is approved."));
  }

  @Override @Transactional
  public AuthResult registerApproved(RegisterRequest r, String ua) {
    String email = r.email().trim().toLowerCase();
    TenantRepository.Created c = create(r, email, "ACTIVE");
    subscriptions.startTrial(c.tenantId());
    audit.record(AuditEvent.tenantUser(c.tenantId(), c.ownerId(), "TENANT_REGISTERED", "tenant", c.tenantId(), Map.of("email", email, "status", "ACTIVE")));
    return respond(new UserView(c.ownerId(), c.tenantId(), r.ownerName().trim(), email, "OWNER", false), ua);
  }

  private TenantRepository.Created create(RegisterRequest r, String email, String status) {
    try { return tenants.createWithOwner(r.restaurantName().trim(), r.ownerName().trim(), email, encoder.encode(r.password()), status); }
    catch (DuplicateKeyException e) { throw ApiException.conflict("EMAIL_TAKEN", "An account with this email already exists"); }
  }

  /** Not transactional as a whole: a failed-attempt counter must be saved even though the login is rejected. */
  @Override
  public AuthResult login(LoginRequest r, String ua) {
    var found = users.findByEmail(r.email().trim());
    if (found.isEmpty()) { encoder.matches(r.password(), dummyHash); throw invalid(); }
    var u = found.get();
    if (u.lockedUntil() != null && u.lockedUntil().isAfter(clock.instant()))
      throw new ApiException(HttpStatus.LOCKED, "ACCOUNT_LOCKED", "Too many attempts. Try again in a few minutes.");
    if (!encoder.matches(r.password(), u.passwordHash())) {
      users.recordFailedLogin(u.id(), maxFailed, lockMinutes);
      audit.record(AuditEvent.tenantUser(u.tenantId(), u.id(), "LOGIN_FAILED", "user", u.id(), Map.of()));
      throw invalid();
    }
    if ("PENDING_APPROVAL".equals(u.tenantStatus()))
      throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_PENDING_APPROVAL", "Your restaurant request is waiting for approval. We will email you as soon as it is approved.");
    if ("REJECTED".equals(u.tenantStatus()))
      throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_REJECTED", "Your restaurant request was not approved. Please contact support.");
    if (!"ACTIVE".equals(u.status()) || !"ACTIVE".equals(u.tenantStatus()))
      throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "This account is not active. Contact your restaurant owner.");
    if (r.role() != null && !r.role().equals(u.role()))
      throw new ApiException(HttpStatus.FORBIDDEN, "ROLE_MISMATCH", "This account is not a " + r.role().toLowerCase() + " account");
    users.recordSuccessfulLogin(u.id());
    audit.record(AuditEvent.tenantUser(u.tenantId(), u.id(), "LOGIN", "user", u.id(), Map.of()));
    return respond(new UserView(u.id(), u.tenantId(), u.name(), u.email(), u.role(), u.mustChangePassword()), ua);
  }

  @Override @Transactional(noRollbackFor = ApiException.class) public AuthResult refresh(String raw, String ua) {
    var rot = sessions.rotate(raw, ua);
    var u = users.findById(rot.userId()).orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Please sign in again"));
    if ("PENDING_APPROVAL".equals(u.tenantStatus()))
      throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_PENDING_APPROVAL", "Your restaurant request is waiting for approval. We will email you as soon as it is approved.");
    if ("REJECTED".equals(u.tenantStatus()))
      throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_REJECTED", "Your restaurant request was not approved. Please contact support.");
    if (!"ACTIVE".equals(u.status()) || !"ACTIVE".equals(u.tenantStatus())) { sessions.endAllSessions(u.id()); throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Please sign in again"); }
    var t = tokens.tenantToken(u.id(), u.tenantId(), u.role());
    return new AuthResult(new TokenResponse(t.token(), t.expiresInSeconds(), new UserView(u.id(), u.tenantId(), u.name(), u.email(), u.role(), u.mustChangePassword())), rot.newToken());
  }
  @Override public void logout(String raw) { if (raw != null && !raw.isBlank()) sessions.endSession(raw); }

  @Override @Transactional public AuthResult changePassword(java.util.UUID userId, java.util.UUID tenantId, String current, String next, String ua) {
    var u = users.findById(userId).filter(x -> x.tenantId().equals(tenantId)).orElseThrow(() -> ApiException.notFound("User"));
    if (!encoder.matches(current, u.passwordHash())) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_CURRENT_PASSWORD", "Your current password is not correct");
    if (encoder.matches(next, u.passwordHash())) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PASSWORD_UNCHANGED", "Choose a password you have not used just now");
    users.setPassword(tenantId, userId, encoder.encode(next));
    sessions.endAllSessions(userId);
    audit.record(AuditEvent.tenantUser(tenantId, userId, "PASSWORD_CHANGED", "user", userId, Map.of()));
    return respond(new UserView(u.id(), u.tenantId(), u.name(), u.email(), u.role(), false), ua);
  }
  @Override public UserView me(java.util.UUID userId, java.util.UUID tenantId) {
    var u = users.findById(userId).filter(x -> x.tenantId().equals(tenantId)).orElseThrow(() -> ApiException.notFound("User"));
    return new UserView(u.id(), u.tenantId(), u.name(), u.email(), u.role(), u.mustChangePassword());
  }

  private static ApiException invalid() { return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Email or password is incorrect"); }
  private AuthResult respond(UserView v, String ua) {
    var t = tokens.tenantToken(v.id(), v.tenantId(), v.role());
    return new AuthResult(new TokenResponse(t.token(), t.expiresInSeconds(), v), sessions.startSession(v.id(), ua));
  }
}
