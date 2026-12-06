package app.galla.platform;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.auth.RefreshTokens;
import app.galla.common.ApiException;
import app.galla.notify.EmailTemplates;
import app.galla.notify.NotificationService;
import app.galla.subscription.PlanLimits;
import app.galla.subscription.SubscriptionService;
import app.galla.subscription.SubscriptionModels.Plan;
import app.galla.subscription.SubscriptionPolicy;
import app.galla.subscription.SubscriptionPorts.InvoiceRepository;
import app.galla.subscription.SubscriptionPorts.PlanRepository;
import app.galla.subscription.SubscriptionPorts.PlatformSettings;
import app.galla.subscription.SubscriptionPorts.SubscriptionRepository;
import app.galla.user.UserRepository;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What the super admin does to one restaurant: onboard it, look inside, manage its users and its plan (plan 18.2, 18.7, 18.9). */
@Service
public class PlatformTenantService {
  private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"; // no look-alikes (0/O, 1/l/I)
  private static final SecureRandom RANDOM = new SecureRandom();

  public record OnboardRequest(String restaurantName, String ownerName, String ownerEmail, String ownerPhone, UUID planId, String outletName, String timezone) {}
  /** The temporary password is returned exactly once; only its hash is stored. */
  public record Onboarded(UUID tenantId, UUID ownerId, String ownerEmail, String temporaryPassword, Instant trialEndsAt) {}

  private final TenantAdminRepository tenants; private final UserRepository users; private final SubscriptionRepository subs; private final PlanRepository plans; private final InvoiceRepository invoices;
  private final PlatformSettings settings; private final PlanLimits limits; private final RefreshTokens sessions; private final PasswordEncoder encoder;
  private final AuditLog audit; private final NotificationService notifications; private final Clock clock; private final SubscriptionService subscriptions;

  PlatformTenantService(TenantAdminRepository tenants, UserRepository users, SubscriptionRepository subs, PlanRepository plans, InvoiceRepository invoices, PlatformSettings settings, PlanLimits limits,
      RefreshTokens sessions, PasswordEncoder encoder, AuditLog audit, NotificationService notifications, Clock clock, SubscriptionService subscriptions) {
    this.subscriptions = subscriptions;
    this.tenants = tenants; this.users = users; this.subs = subs; this.plans = plans; this.invoices = invoices; this.settings = settings; this.limits = limits; this.sessions = sessions;
    this.encoder = encoder; this.audit = audit; this.notifications = notifications; this.clock = clock;
  }

  /** A restaurant that registered itself becomes usable: with the free trial, or locked until it pays when the super admin chooses no trial. A rejected request may be approved later. */
  @Transactional public void approve(UUID adminId, UUID tenantId, boolean startTrial, String note) {
    var t = tenants.find(tenantId).orElseThrow(() -> ApiException.notFound("Restaurant"));
    if (!"PENDING_APPROVAL".equals(t.status()) && !"REJECTED".equals(t.status())) throw ApiException.conflict("NOT_PENDING", "This restaurant is not waiting for approval");
    String clean = note == null || note.isBlank() ? null : note.trim();
    int trialDays = 0;
    if (startTrial) { subscriptions.startTrial(tenantId); trialDays = plans.findDefaultActive().map(Plan::trialDays).orElse(0); }
    else subscriptions.startWithoutTrial(tenantId);
    tenants.decide(tenantId, "ACTIVE", clean);
    audit.record(AuditEvent.platformUser(tenantId, adminId, "TENANT_APPROVED", "tenant", tenantId, Map.of("trial", startTrial), clean));
    notifications.emailOwners(tenantId, "REGISTRATION_APPROVED", approvedVars(trialDays, clean), "approved:" + tenantId);
  }

  private Map<String, String> approvedVars(int trialDays, String note) {
    var m = new java.util.HashMap<String, String>(); m.put("trialDays", String.valueOf(trialDays)); m.put("decidedAt", EmailTemplates.when(clock.instant()));
    if (note != null) m.put("note", note);
    return m;
  }

  @Transactional public void reject(UUID adminId, UUID tenantId, String reason) {
    requireReason(reason);
    var t = tenants.find(tenantId).orElseThrow(() -> ApiException.notFound("Restaurant"));
    if (!"PENDING_APPROVAL".equals(t.status())) throw ApiException.conflict("NOT_PENDING", "This restaurant is not waiting for approval");
    tenants.decide(tenantId, "REJECTED", reason.trim());
    audit.record(AuditEvent.platformUser(tenantId, adminId, "TENANT_REJECTED", "tenant", tenantId, Map.of(), reason.trim()));
    notifications.emailOwners(tenantId, "REGISTRATION_REJECTED", Map.of("reason", reason.trim(), "decidedAt", EmailTemplates.when(clock.instant())), "rejected:" + tenantId);
  }

  static String temporaryPassword() {
    var sb = new StringBuilder(14);
    for (int i = 0; i < 14; i++) sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
    return sb.toString();
  }

  @Transactional public Onboarded onboard(UUID adminId, OnboardRequest r) {
    String email = r.ownerEmail().trim().toLowerCase();
    if (users.findByEmail(email).isPresent()) throw ApiException.conflict("EMAIL_TAKEN", "An account with this email already exists");
    Plan plan = (r.planId() == null ? plans.findDefaultActive() : plans.findById(r.planId()).filter(Plan::active))
        .orElseThrow(() -> new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PLAN_NOT_AVAILABLE", "Choose an active plan"));
    String tz = r.timezone() == null || r.timezone().isBlank() ? "Asia/Kolkata" : r.timezone().trim();
    try { ZoneId.of(tz); } catch (java.time.DateTimeException e) { throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "Unknown timezone " + tz); }
    String temp = temporaryPassword();
    UUID tenant, owner;
    try {
      tenant = tenants.createTenant(r.restaurantName().trim(), r.ownerName().trim(), email, blankToNull(r.ownerPhone()), adminId);
      owner = tenants.createOwner(tenant, r.ownerName().trim(), email, blankToNull(r.ownerPhone()), encoder.encode(temp));
    } catch (DuplicateKeyException e) { throw ApiException.conflict("EMAIL_TAKEN", "An account with this email already exists"); }
    tenants.createOutlet(tenant, r.outletName() == null || r.outletName().isBlank() ? r.restaurantName().trim() : r.outletName().trim(), tz);
    Instant trialEnd = clock.instant().plus(Duration.ofDays(plan.trialDays()));
    subs.create(tenant, plan, trialEnd, Integer.parseInt(settings.get("default_grace_days", "7")));
    audit.record(AuditEvent.platformUser(tenant, adminId, "TENANT_CREATED", "tenant", tenant, Map.of("plan", plan.code(), "ownerEmail", email, "trialEndsAt", trialEnd.toString()), null));
    notifications.emailOwners(tenant, "TENANT_WELCOME", Map.of("email", email, "password", temp), "welcome:" + tenant);
    return new Onboarded(tenant, owner, email, temp, trialEnd);
  }
  private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }

  /** Everything the restaurant detail screen shows: contact, subscription, usage against the plan, outlets. */
  @Transactional(readOnly = true) public Map<String, Object> detail(UUID tenantId) {
    var t = tenants.find(tenantId).orElseThrow(() -> ApiException.notFound("Restaurant"));
    var out = new LinkedHashMap<String, Object>();
    out.put("id", t.id()); out.put("name", t.name()); out.put("status", t.status()); out.put("contactName", t.contactName()); out.put("contactEmail", t.contactEmail());
    out.put("contactPhone", t.contactPhone()); out.put("createdAt", t.createdAt()); out.put("deactivatedReason", t.deactivatedReason());
    var s = subs.findByTenant(tenantId, false);
    if (s.isPresent()) {
      var sub = s.get(); var plan = plans.findById(sub.planId()).orElseThrow();
      var m = new LinkedHashMap<String, Object>();
      m.put("planId", plan.id()); m.put("plan", plan.name()); m.put("cycle", sub.cycle()); m.put("status", sub.status()); m.put("cancelAtPeriodEnd", sub.cancelAtPeriodEnd());
      m.put("effectiveStatus", SubscriptionPolicy.effective(sub.status(), sub.trialEndsAt(), sub.periodEnd(), sub.graceDays(), sub.cancelAtPeriodEnd(), clock.instant()).name());
      m.put("trialEndsAt", sub.trialEndsAt()); m.put("periodEnd", sub.periodEnd()); m.put("graceDays", sub.graceDays()); m.put("pendingPlanId", sub.pendingPlanId());
      out.put("subscription", m);
      var byRole = tenants.activeUsersByRole(tenantId);
      out.put("usage", Map.of("usersActive", byRole.values().stream().mapToInt(Integer::intValue).sum(), "maxUsers", plan.maxUsers(), "byRole", byRole, "roleLimits", plan.roleLimits(),
          "outlets", subs.outletCount(tenantId), "maxOutlets", plan.maxOutlets()));
    }
    out.put("outlets", tenants.outlets(tenantId));
    return out;
  }

  @Transactional(readOnly = true) public List<UserRepository.Member> users(UUID tenantId) {
    tenants.find(tenantId).orElseThrow(() -> ApiException.notFound("Restaurant"));
    return users.list(tenantId);
  }

  /** Disabling ends the user's sessions at once; enabling re-checks the plan limits. A restaurant always keeps one active owner. */
  @Transactional public void setUserActive(UUID adminId, UUID tenantId, UUID userId, boolean active, String reason) {
    requireReason(reason);
    var m = users.findMember(tenantId, userId).orElseThrow(() -> ApiException.notFound("User"));
    if (active) {
      if ("DISABLED".equals(m.status())) limits.checkCanAddUser(tenantId, m.role());
    } else if ("OWNER".equals(m.role()) && "ACTIVE".equals(m.status()) && users.countActiveWithRole(tenantId, "OWNER") <= 1) {
      throw ApiException.conflict("LAST_OWNER", "A restaurant must keep at least one active owner");
    }
    users.update(tenantId, userId, null, null, active ? "ACTIVE" : "DISABLED");
    if (!active) sessions.endAllSessions(userId);
    audit.record(AuditEvent.platformUser(tenantId, adminId, active ? "USER_ENABLED" : "USER_DISABLED", "user", userId, Map.of("email", m.email()), reason.trim()));
  }

  /** Returns a new temporary password, shown once. */
  @Transactional public String resetPassword(UUID adminId, UUID tenantId, UUID userId, String reason) {
    requireReason(reason);
    var m = users.findMember(tenantId, userId).orElseThrow(() -> ApiException.notFound("User"));
    String temp = temporaryPassword();
    users.setTemporaryPassword(tenantId, userId, encoder.encode(temp));
    sessions.endAllSessions(userId);
    audit.record(AuditEvent.platformUser(tenantId, adminId, "USER_PASSWORD_RESET", "user", userId, Map.of("email", m.email()), reason.trim()));
    return temp;
  }

  /** immediate=true switches the plan now; otherwise it is used from the next invoice. Limits are validated either way. */
  @Transactional public void changePlan(UUID adminId, UUID tenantId, UUID planId, boolean immediate, String reason) {
    requireReason(reason);
    var s = subs.findByTenant(tenantId, true).orElseThrow(() -> ApiException.notFound("Subscription"));
    Plan target = plans.findById(planId).filter(Plan::active).orElseThrow(() -> ApiException.notFound("Plan"));
    if (!target.id().equals(s.planId())) limits.checkCanSwitchTo(tenantId, target);
    UUID pending = target.id().equals(s.planId()) ? null : target.id();
    if ((!java.util.Objects.equals(pending, s.pendingPlanId()) || (immediate && pending != null)) && invoices.findOpen(tenantId).isPresent())
      throw ApiException.conflict("OPEN_INVOICE", "Resolve the unpaid subscription invoice before changing the plan. If payment was submitted, review the claim first.");
    subs.setPendingPlan(s.id(), pending);
    if (immediate) subs.applyPendingPlan(s.id());
    audit.record(AuditEvent.platformUser(tenantId, adminId, "PLAN_CHANGED", "subscription", s.id(), Map.of("plan", target.name(), "immediate", immediate), reason.trim()));
  }

  @Transactional public void setGrace(UUID adminId, UUID tenantId, int days, String reason) {
    requireReason(reason);
    if (days < 0 || days > 60) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "Grace days must be between 0 and 60");
    var s = subs.findByTenant(tenantId, true).orElseThrow(() -> ApiException.notFound("Subscription"));
    subs.setGraceDays(s.id(), days);
    audit.record(AuditEvent.platformUser(tenantId, adminId, "GRACE_CHANGED", "subscription", s.id(), Map.of("graceDays", days), reason.trim()));
  }

  @Transactional public void cancel(UUID adminId, UUID tenantId, String reason) {
    requireReason(reason);
    var s = subs.findByTenant(tenantId, true).orElseThrow(() -> ApiException.notFound("Subscription"));
    subs.markCancelled(s.id());
    audit.record(AuditEvent.platformUser(tenantId, adminId, "SUBSCRIPTION_CANCELLED", "subscription", s.id(), Map.of(), reason.trim()));
  }
  /** Restarts a cancelled subscription; the restaurant then pays a fresh invoice like any lapsed one. */
  @Transactional public void restart(UUID adminId, UUID tenantId, String reason) {
    requireReason(reason);
    var s = subs.findByTenant(tenantId, true).orElseThrow(() -> ApiException.notFound("Subscription"));
    if (!"CANCELLED".equals(s.status())) throw ApiException.conflict("NOT_CANCELLED", "This subscription is not cancelled");
    subs.restart(s.id());
    audit.record(AuditEvent.platformUser(tenantId, adminId, "SUBSCRIPTION_RESTARTED", "subscription", s.id(), Map.of(), reason.trim()));
  }

  private static void requireReason(String r) { if (r == null || r.trim().length() < 3) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "REASON_REQUIRED", "Please give a reason"); }
}
