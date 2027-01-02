package app.galla.platform;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.notify.NotificationService;
import app.galla.subscription.SubscriptionModels.*;
import app.galla.subscription.SubscriptionPolicy;
import app.galla.subscription.SubscriptionPorts.*;
import app.galla.subscription.UpiLink;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What the super admin does: confirm or reject payments, set the UPI id, prices and policies. */
@Service
public class PlatformBillingService {
  private final ClaimRepository claims; private final InvoiceRepository invoices; private final SubscriptionRepository subs; private final PlanRepository plans;
  private final app.galla.help.PlatformHelpService help; private final PlatformSettings settings; private final AuditLog audit; private final Clock clock; private final NotificationService notifications;
  private final app.galla.subscription.RegistrationPolicy registration;
  private static final java.time.format.DateTimeFormatter DAY = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy").withZone(java.time.ZoneId.of("Asia/Kolkata"));
  PlatformBillingService(ClaimRepository claims, InvoiceRepository invoices, SubscriptionRepository subs, PlanRepository plans, PlatformSettings settings, AuditLog audit, Clock clock, NotificationService notifications, app.galla.help.PlatformHelpService help, app.galla.subscription.RegistrationPolicy registration) {
    this.notifications = notifications; this.help = help; this.registration = registration;
    this.claims = claims; this.invoices = invoices; this.subs = subs; this.plans = plans; this.settings = settings; this.audit = audit; this.clock = clock;
  }

  public List<Map<String, Object>> claims(String status) { return claims.list(status); }

  /** Confirming a claim = "I saw the money in my account". Records the payment, marks the invoice paid and (re)activates the subscription. */
  @Transactional public void confirm(UUID claimId, UUID adminId) {
    Claim initial = claims.findClaim(claimId, false).orElseThrow(() -> ApiException.notFound("Claim"));
    Sub s = subs.findByTenant(initial.tenantId(), true).orElseThrow(() -> ApiException.notFound("Subscription"));
    Claim c = claims.findClaim(claimId, true).orElseThrow(() -> ApiException.notFound("Claim"));
    if (!"PENDING".equals(c.status())) throw ApiException.conflict("CLAIM_NOT_PENDING", "This claim was already reviewed");
    Invoice inv = invoices.findInvoice(c.invoiceId(), true).orElseThrow(() -> ApiException.notFound("Invoice"));
    if (!"DUE".equals(inv.status())) throw ApiException.conflict("INVOICE_NOT_DUE", "This invoice is no longer due");
    settle(inv, s, "UPI", c.utr(), clock.instant(), null, adminId);
    claims.review(claimId, "CONFIRMED", adminId, null);
    notifications.emailOwners(inv.tenantId(), "PAYMENT_CONFIRMED", Map.of("amount", inv.total().toPlainString(), "invoice", inv.number(), "date", DAY.format(inv.periodEnd())), "paid:" + claimId);
    audit.record(AuditEvent.platformUser(inv.tenantId(), adminId, "PAYMENT_CONFIRMED", "payment_claim", claimId, Map.of("invoice", inv.number(), "utr", c.utr(), "periodEnd", inv.periodEnd().toString()), null));
  }

  /** Marks the invoice paid and moves the subscription into the paid period (same continuity rules whether the money came by UPI claim or was recorded by hand). */
  private void settle(Invoice inv, Sub s, String method, String reference, Instant receivedAt, String notes, UUID adminId) {
    boolean reanchor = s.anchor() == null || !inv.cycle().equals(s.cycle()) || s.periodEnd() == null || inv.periodStart().isAfter(s.periodEnd());
    invoices.recordPayment(inv.tenantId(), inv.id(), method, inv.total(), reference, receivedAt, notes, adminId);
    invoices.markPaid(inv.id());
    subs.applyPendingPlan(s.id());
    subs.activate(s.id(), inv.cycle(), inv.amountBeforeTax(), reanchor ? inv.periodStart() : s.anchor(), reanchor ? 0 : s.periodNumber() + 1, inv.periodStart(), inv.periodEnd());
  }

  private static final Set<String> METHODS = Set.of("BANK_TRANSFER", "UPI", "CARD", "CASH", "OTHER");
  /** Super admin records money received outside the UPI claim flow. The full invoice amount only; a duplicate submit hits the Idempotency-Key filter, and a second payment finds the invoice already PAID. */
  @Transactional public void recordPayment(UUID adminId, UUID invoiceId, String method, String amount, String reference, Instant receivedAt, String notes) {
    if (!METHODS.contains(method)) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "Unknown payment method");
    Invoice initial = invoices.findInvoice(invoiceId, false).orElseThrow(() -> ApiException.notFound("Invoice"));
    Sub s = subs.findByTenant(initial.tenantId(), true).orElseThrow(() -> ApiException.notFound("Subscription"));
    Invoice inv = invoices.findInvoice(invoiceId, true).orElseThrow(() -> ApiException.notFound("Invoice"));
    if (!"DUE".equals(inv.status())) throw ApiException.conflict("INVOICE_NOT_DUE", "This invoice is no longer due");
    if (new BigDecimal(amount).compareTo(inv.total()) != 0) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "AMOUNT_MISMATCH", "Record the full invoice amount of " + inv.total().toPlainString());
    if (receivedAt.isAfter(clock.instant().plusSeconds(300))) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "The received date cannot be in the future");
    settle(inv, s, method, reference, receivedAt, notes, adminId);
    claims.findPending(inv.id()).ifPresent(c -> claims.review(c.id(), "CONFIRMED", adminId, "Payment recorded by hand"));
    notifications.emailOwners(inv.tenantId(), "PAYMENT_CONFIRMED", Map.of("amount", inv.total().toPlainString(), "invoice", inv.number(), "date", DAY.format(inv.periodEnd())), "paid:" + inv.id());
    audit.record(AuditEvent.platformUser(inv.tenantId(), adminId, "PAYMENT_RECORDED", "subscription_invoice", inv.id(), Map.of("invoice", inv.number(), "method", method, "amount", amount), notes));
  }
  @Transactional public void voidInvoice(UUID adminId, UUID invoiceId, String reason) {
    requireReason(reason);
    Invoice inv = invoices.findInvoice(invoiceId, true).orElseThrow(() -> ApiException.notFound("Invoice"));
    if (!"DUE".equals(inv.status())) throw ApiException.conflict("INVOICE_NOT_DUE", "Only an unpaid invoice can be voided");
    if (claims.findPending(inv.id()).isPresent()) throw ApiException.conflict("CLAIM_PENDING", "A payment claim is waiting for review on this invoice. Confirm or reject it first.");
    invoices.voidInvoice(inv.id(), reason.trim());
    audit.record(AuditEvent.platformUser(inv.tenantId(), adminId, "INVOICE_VOIDED", "subscription_invoice", inv.id(), Map.of("invoice", inv.number()), reason.trim()));
  }
  public List<Map<String, Object>> invoiceList(String status, UUID tenantId) { return invoices.listAll(status == null || status.isBlank() ? null : status, tenantId, 200); }

  @Transactional public void reject(UUID claimId, UUID adminId, String note) {
    if (note == null || note.trim().length() < 3) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "REASON_REQUIRED", "Please give a reason");
    Claim c = claims.findClaim(claimId, true).orElseThrow(() -> ApiException.notFound("Claim"));
    if (!"PENDING".equals(c.status())) throw ApiException.conflict("CLAIM_NOT_PENDING", "This claim was already reviewed");
    claims.review(claimId, "REJECTED", adminId, note.trim());
    notifications.emailOwners(c.tenantId(), "PAYMENT_REJECTED", Map.of("utr", c.utr(), "reason", note.trim()), "rejected:" + claimId);
    audit.record(AuditEvent.platformUser(c.tenantId(), adminId, "PAYMENT_REJECTED", "payment_claim", claimId, Map.of("utr", c.utr()), note.trim()));
  }

  // ---- settings
  private static final Set<String> EDITABLE = Set.of("upi_vpa", "upi_payee_name", "expired_access_mode", "default_grace_days", "invoice_tax_percent", "invoice_tax_label", "invoice_lead_days", "registration_requires_approval");
  public Map<String, String> settings() {
    var m = new java.util.LinkedHashMap<>(settings.allSettings());
    m.putIfAbsent(app.galla.subscription.RegistrationPolicy.KEY, String.valueOf(registration.requiresApproval()));
    return m;
  }
  @Transactional public Map<String, String> updateSettings(UUID adminId, Map<String, String> in) {
    for (var e : in.entrySet()) {
      if (!EDITABLE.contains(e.getKey())) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "Unknown setting " + e.getKey());
      String v = e.getValue() == null ? "" : e.getValue().trim(); validate(e.getKey(), v);
      settings.put(e.getKey(), v);
    }
    audit.record(AuditEvent.platformUser(null, adminId, "PLATFORM_SETTINGS_CHANGED", "platform_settings", "settings", Map.copyOf(in), null));
    return settings();
  }
  private static void validate(String k, String v) {
    boolean ok = switch (k) {
      case "upi_vpa" -> UpiLink.VPA.matcher(v).matches();
      case "upi_payee_name" -> v.length() >= 2 && v.length() <= 60 && v.matches("^[\\p{L}0-9 .&'-]+$");
      case "registration_requires_approval" -> v.equals("true") || v.equals("false");
      case "expired_access_mode" -> v.equals("LOCKED") || v.equals("READ_ONLY");
      case "default_grace_days", "invoice_lead_days" -> v.matches("^\\d{1,2}$") && Integer.parseInt(v) <= 60;
      case "invoice_tax_percent" -> v.matches("^\\d{1,3}(\\.\\d{1,2})?$") && new BigDecimal(v).compareTo(BigDecimal.valueOf(100)) <= 0;
      default -> v.length() <= 20;
    };
    if (!ok) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "Invalid value for " + k);
  }

  // ---- plans and restaurants
  public List<Plan> plans() { return plans.allPlans(); }
  @Transactional public Plan createPlan(UUID adminId, String code, String name, String monthly, String quarterly, String yearly, int trial, int users, int outlets, Map<String, Integer> roleLimits, Map<String, Boolean> features) {
    validateLimits(roleLimits, features);
    BigDecimal m = new BigDecimal(monthly), y = new BigDecimal(yearly), q = quarterly == null || quarterly.isBlank() ? BigDecimal.ZERO : new BigDecimal(quarterly);
    if (m.signum() <= 0 || y.signum() <= 0) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "Prices must be above zero");
    if (plans.allPlans().stream().anyMatch(p -> p.code().equalsIgnoreCase(code))) throw ApiException.conflict("PLAN_CODE_TAKEN", "A plan with this code already exists");
    var p = plans.create(code.toUpperCase(), name.trim(), m, q, y, trial, users, outlets, roleLimits == null ? Map.of() : roleLimits, features == null ? Map.of() : features);
    audit.record(AuditEvent.platformUser(null, adminId, "PLAN_CREATED", "plan", p.id(), Map.of("code", p.code()), null));
    return p;
  }
  @Transactional public Plan updatePlan(UUID adminId, UUID id, String name, String monthly, String quarterly, String yearly, Integer trial, Integer users, Integer outlets, Boolean active, Map<String, Integer> roleLimits, Map<String, Boolean> features) {
    validateLimits(roleLimits, features);
    BigDecimal m = monthly == null ? null : new BigDecimal(monthly), y = yearly == null ? null : new BigDecimal(yearly), q = quarterly == null ? null : new BigDecimal(quarterly);
    var p = plans.update(id, name, m, q, y, trial, users, outlets, active, roleLimits, features).orElseThrow(() -> ApiException.notFound("Plan"));
    audit.record(AuditEvent.platformUser(null, adminId, "PLAN_UPDATED", "plan", id, Map.of("monthly", p.priceMonthly().toPlainString(), "quarterly", p.priceQuarterly().toPlainString(), "yearly", p.priceYearly().toPlainString()), null));
    return p;
  }
  // ---- email log
  public Map<String, Object> mailLog() { return Map.of("counts", notifications.mailCounts(), "rows", notifications.mailLog(200)); }
  @Transactional public void retryMail(UUID adminId, UUID id) {
    if (!notifications.retryMail(id)) throw ApiException.conflict("NOT_FAILED", "Only an email that failed can be sent again");
    audit.record(AuditEvent.platformUser(null, adminId, "EMAIL_RETRIED", "notification", id, Map.of(), null));
  }
  /** Deletes a plan the super admin created. The built-in STANDARD plan, a plan any restaurant is on, and the last active plan stay. */
  @Transactional public void deletePlan(UUID adminId, UUID id) {
    var p = plans.findById(id).orElseThrow(() -> ApiException.notFound("Plan"));
    if (p.code().equalsIgnoreCase("STANDARD")) throw ApiException.conflict("PLAN_PROTECTED", "The Standard plan is built in and cannot be deleted. You can edit its prices.");
    if (plans.inUse(id)) throw ApiException.conflict("PLAN_IN_USE", "Restaurants are using this plan. Move them to another plan first, or switch the plan off so no new restaurant can choose it.");
    if (p.active() && plans.activePlans().stream().noneMatch(x -> !x.id().equals(id))) throw ApiException.conflict("PLAN_LAST_ACTIVE", "This is the only active plan. Keep at least one active plan.");
    if (!plans.delete(id)) throw ApiException.notFound("Plan");
    audit.record(AuditEvent.platformUser(null, adminId, "PLAN_DELETED", "plan", id, Map.of("code", p.code()), null));
  }
  private static final Set<String> ROLES = Set.of("OWNER", "MANAGER", "CASHIER", "CAPTAIN", "KITCHEN", "RIDER", "INVENTORY", "ACCOUNTANT");
  private static void validateLimits(Map<String, Integer> roleLimits, Map<String, Boolean> features) {
    if (roleLimits != null) for (var e : roleLimits.entrySet())
      if (!ROLES.contains(e.getKey()) || e.getValue() == null || e.getValue() < 0 || e.getValue() > 1000) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "Invalid role limit " + e.getKey());
    if (features != null) for (var k : features.keySet()) if (!app.galla.subscription.FeatureGate.KNOWN.contains(k)) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "Unknown feature " + k);
  }
  /** All restaurants, optionally narrowed by a name/email search and by status (an effective status such as TRIALING, or SUSPENDED_BY_ADMIN for a deactivated restaurant). */
  public List<Map<String, Object>> restaurants(String q, String status) {
    String needle = q == null ? "" : q.trim().toLowerCase();
    return allRestaurants().stream()
        .filter(r -> needle.isEmpty() || String.valueOf(r.get("name")).toLowerCase().contains(needle) || String.valueOf(r.get("email")).toLowerCase().contains(needle))
        .filter(r -> status == null || status.isBlank() || ("SUSPENDED_BY_ADMIN".equals(status) ? "SUSPENDED".equals(r.get("tenantStatus"))
            : "PENDING_APPROVAL".equals(status) || "REJECTED".equals(status) ? status.equals(r.get("tenantStatus")) : status.equals(String.valueOf(r.get("effectiveStatus")))))
        .toList();
  }
  public List<Map<String, Object>> restaurants() { return restaurants(null, null); }
  private List<Map<String, Object>> allRestaurants() {
    var all = new ArrayList<RestaurantRow>();
    for (int offset = 0; ; offset += 200) { var page = subs.overviewPage(200, offset); all.addAll(page); if (page.size() < 200) break; }
    return view(all);
  }
  /** Keeps the JSON the console already reads (same keys) and adds the status as of now. */
  private List<Map<String, Object>> view(List<RestaurantRow> rows) {
    var out = new ArrayList<Map<String, Object>>(); var now = clock.instant();
    for (var r : rows) {
      var m = new java.util.LinkedHashMap<String, Object>();
      m.put("tenantId", r.tenantId()); m.put("name", r.name()); m.put("tenantStatus", r.tenantStatus()); m.put("email", r.email()); m.put("plan", r.plan()); m.put("status", r.status());
      m.put("trialEndsAt", r.trialEndsAt()); m.put("periodEnd", r.periodEnd()); m.put("graceDays", r.graceDays()); m.put("cancelAtPeriodEnd", r.cancelAtPeriodEnd()); m.put("createdAt", r.createdAt());
      if (r.status() != null) m.put("effectiveStatus", SubscriptionPolicy.effective(r.status(), r.trialEndsAt(), r.periodEnd(), r.graceDays(), r.cancelAtPeriodEnd(), now).name());
      out.add(m);
    }
    return out;
  }

  // ---- restaurant actions
  /** Gives a restaurant still in its trial more days, counted from the later of now and the current end. */
  @Transactional public Instant extendTrial(UUID adminId, UUID tenantId, int days, String reason) {
    if (days < 1 || days > 90) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "Days must be between 1 and 90");
    requireReason(reason);
    Sub s = subs.findByTenant(tenantId, true).orElseThrow(() -> ApiException.notFound("Restaurant"));
    Instant base = s.trialEndsAt() != null && s.trialEndsAt().isAfter(clock.instant()) ? s.trialEndsAt() : clock.instant();
    Instant end = base.plus(java.time.Duration.ofDays(days));
    if (!subs.setTrialEnd(s.id(), end)) throw ApiException.conflict("NOT_IN_TRIAL", "This restaurant is not on a free trial");
    audit.record(AuditEvent.platformUser(tenantId, adminId, "TRIAL_EXTENDED", "subscription", s.id(), Map.of("days", days, "trialEndsAt", end.toString()), reason.trim()));
    return end;
  }
  @Transactional public void suspendRestaurant(UUID adminId, UUID tenantId, String reason) { setStatus(adminId, tenantId, "SUSPENDED", "RESTAURANT_SUSPENDED", reason); }
  @Transactional public void reactivateRestaurant(UUID adminId, UUID tenantId, String reason) { setStatus(adminId, tenantId, "ACTIVE", "RESTAURANT_REACTIVATED", reason); }
  private void setStatus(UUID adminId, UUID tenantId, String status, String action, String reason) {
    requireReason(reason);
    if (!subs.setTenantStatus(tenantId, status)) throw ApiException.notFound("Restaurant");
    audit.record(AuditEvent.platformUser(tenantId, adminId, action, "tenant", tenantId, Map.of("status", status), reason.trim()));
    notifications.emailOwners(tenantId, "SUSPENDED".equals(status) ? "RESTAURANT_SUSPENDED" : "RESTAURANT_REACTIVATED", Map.of("reason", reason.trim(), "decidedAt", app.galla.notify.EmailTemplates.when(clock.instant())), "tenant-status:" + tenantId + ":" + action + ":" + clock.millis());
  }
  private static void requireReason(String r) { if (r == null || r.trim().length() < 3) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "REASON_REQUIRED", "Please give a reason"); }

  /** Headline numbers for the platform home screen. */
  public Map<String, Object> dashboard() {
    var counts = new java.util.TreeMap<String, Integer>();
    int suspendedByAdmin = 0, pendingApproval = 0;
    var restaurants = allRestaurants();
    for (var r : restaurants) {
      if ("PENDING_APPROVAL".equals(r.get("tenantStatus"))) { pendingApproval++; continue; }
      if ("REJECTED".equals(r.get("tenantStatus"))) continue;
      if ("SUSPENDED".equals(r.get("tenantStatus"))) { suspendedByAdmin++; continue; }
      counts.merge(String.valueOf(r.getOrDefault("effectiveStatus", "NO_SUBSCRIPTION")), 1, Integer::sum);
    }
    var monthStart = clock.instant().atZone(java.time.ZoneOffset.UTC).withDayOfMonth(1).toLocalDate().atStartOfDay(java.time.ZoneOffset.UTC).toInstant();
    var m = new java.util.LinkedHashMap<String, Object>();
    m.put("restaurantsByStatus", counts); m.put("suspendedByAdmin", suspendedByAdmin); m.put("pendingApproval", pendingApproval);
    m.put("pendingPayments", claims.list("PENDING").size());
    m.put("collectedThisMonth", invoices.paidTotalSince(monthStart).toPlainString());
    var soon = clock.instant().plus(java.time.Duration.ofDays(7));
    var ending = new ArrayList<Map<String, Object>>();
    for (var r : restaurants) {
      if (!"TRIALING".equals(r.get("effectiveStatus")) || !(r.get("trialEndsAt") instanceof Instant end) || end.isAfter(soon)) continue;
      ending.add(Map.of("tenantId", r.get("tenantId"), "name", r.get("name"), "trialEndsAt", end));
    }
    ending.sort(java.util.Comparator.comparing(x -> (Instant) x.get("trialEndsAt")));
    m.put("trialsEnding", ending);
    var overdue = new ArrayList<Map<String, Object>>();
    for (var inv : invoices.listAll("DUE", null, 200)) if (inv.get("dueAt") instanceof Instant due && due.isBefore(clock.instant())) overdue.add(inv);
    m.put("overdueInvoices", overdue);
    m.put("estimatedMrr", subs.mrrByCurrency(clock.instant()));
    m.put("openTickets", help.openTickets());
    m.put("averageRating30d", help.averageRating30d());
    return m;
  }
}
