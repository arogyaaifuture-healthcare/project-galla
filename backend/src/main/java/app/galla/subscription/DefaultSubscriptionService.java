package app.galla.subscription;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.subscription.SubscriptionDtos.*;
import app.galla.subscription.SubscriptionModels.*;
import app.galla.subscription.SubscriptionPolicy.Effective;
import app.galla.subscription.SubscriptionPorts.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultSubscriptionService implements SubscriptionService {
  private final PlanRepository plans; private final SubscriptionRepository subs; private final InvoiceRepository invoices; private final ClaimRepository claims;
  private final PlatformSettings settings; private final AuditLog audit; private final Clock clock; private final PlanLimits limits;
  private final app.galla.notify.NotificationService notifications;
  DefaultSubscriptionService(PlanRepository plans, SubscriptionRepository subs, InvoiceRepository invoices, ClaimRepository claims, PlatformSettings settings, AuditLog audit, Clock clock, PlanLimits limits, app.galla.notify.NotificationService notifications) {
    this.limits = limits; this.notifications = notifications;
    this.plans = plans; this.subs = subs; this.invoices = invoices; this.claims = claims; this.settings = settings; this.audit = audit; this.clock = clock;
  }
  private int intSetting(String key, int fallback) { try { return Integer.parseInt(settings.get(key, String.valueOf(fallback))); } catch (NumberFormatException e) { return fallback; } }
  private Effective effective(Sub s) { return SubscriptionPolicy.effective(s.status(), s.trialEndsAt(), s.periodEnd(), s.graceDays(), s.cancelAtPeriodEnd(), clock.instant()); }
  private boolean renewalAvailable(Sub s, Effective e, Instant now) {
    return e != Effective.ACTIVE || !now.isBefore(s.periodEnd().minus(Duration.ofDays(intSetting("invoice_lead_days", 7))));
  }
  private Sub sub(UUID tenant, boolean lock) { return subs.findByTenant(tenant, lock).orElseThrow(() -> ApiException.notFound("Subscription")); }
  private java.util.Optional<Invoice> lockOpenInvoice(UUID tenant) {
    return invoices.findOpen(tenant).flatMap(i -> invoices.findInvoice(i.id(), true)).filter(i -> "DUE".equals(i.status()));
  }

  @Override @Transactional public void startTrial(UUID tenantId) {
    Plan p = plans.findDefaultActive().orElseThrow(() -> new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "NO_PLAN_AVAILABLE", "Sign-up is not open yet. Please try again later."));
    Instant end = clock.instant().plus(Duration.ofDays(p.trialDays()));
    subs.create(tenantId, p, end, intSetting("default_grace_days", 7));
    audit.record(AuditEvent.system(tenantId, "TRIAL_STARTED", "subscription", tenantId, Map.of("plan", p.code(), "trialEndsAt", end.toString())));
  }

  /** Approved without a free trial: the restaurant can sign in but only the Subscription page works until its first payment is confirmed. */
  @Override @Transactional public void startWithoutTrial(UUID tenantId) {
    Plan p = plans.findDefaultActive().orElseThrow(() -> new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "NO_PLAN_AVAILABLE", "No plan is available. Create or activate a plan first."));
    subs.create(tenantId, p, null, intSetting("default_grace_days", 7));
    audit.record(AuditEvent.system(tenantId, "SUBSCRIPTION_CREATED_NO_TRIAL", "subscription", tenantId, Map.of("plan", p.code())));
  }

  private record PlatformUpi(String vpa, String name) {
    boolean configured() { return !vpa.isBlank() && !name.isBlank(); }
  }
  private PlatformUpi platformUpi() { return new PlatformUpi(settings.get("upi_vpa", ""), settings.get("upi_payee_name", "")); }
  private InvoiceView invoiceView(Invoice i, PlatformUpi upi) {
    String uri = upi.configured() ? UpiLink.build(upi.vpa(), upi.name(), i.total(), i.number()) : null;
    return new InvoiceView(i.id(), i.number(), i.total().toPlainString(), i.currency(), i.cycle(), i.periodStart(), i.periodEnd(), i.status(), uri);
  }
  private InvoiceView invoiceView(Invoice i) { return invoiceView(i, platformUpi()); }

  @Override @Transactional(readOnly = true) public SubscriptionView view(UUID tenantId) {
    Sub s = sub(tenantId, false); Plan current = plans.findById(s.planId()).orElseThrow(() -> ApiException.notFound("Plan"));
    Plan p = billedPlan(s, current);
    Effective e = effective(s); Instant now = clock.instant();
    Instant end = "TRIALING".equals(s.status()) ? s.trialEndsAt() : s.periodEnd();
    long days = end != null && now.isBefore(end) ? (Duration.between(now, end).toHours() + 23) / 24 : 0;
    var open = invoices.findOpen(tenantId); var upi = platformUpi();
    ClaimView pending = open.flatMap(i -> claims.findPending(i.id())).map(c -> new ClaimView(c.id(), c.utr(), c.status(), c.createdAt(), c.reviewNote())).orElse(null);
    return new SubscriptionView(e.name(), current.name(), s.cycle(), s.trialEndsAt(), s.periodEnd(), days, p.priceMonthly().signum() > 0 && p.priceYearly().signum() > 0,
        p.priceMonthly().toPlainString(), p.priceQuarterly().toPlainString(), p.priceYearly().toPlainString(), p.currency(), settings.get("expired_access_mode", "LOCKED"),
        upi.configured(), open.map(i -> invoiceView(i, upi)).orElse(null), pending, s.cancelAtPeriodEnd(), p.id().equals(current.id()) ? null : p.name(), current.features(), current.maxUsers(), current.maxOutlets(), current.roleLimits(), renewalAvailable(s, e, now));
  }

  /** The plan the next invoice is priced on: the one the restaurant chose to move to, if it is still on offer. */
  private Plan billedPlan(Sub s, Plan current) {
    return s.pendingPlanId() == null ? current : plans.findById(s.pendingPlanId()).filter(Plan::active).orElse(current);
  }

  @Override @Transactional(readOnly = true) public java.util.List<PlanOption> plans(UUID tenantId) {
    Sub s = sub(tenantId, false);
    return plans.activePlans().stream().map(p -> new PlanOption(p.id(), p.name(), p.priceMonthly().toPlainString(), p.priceQuarterly().toPlainString(), p.priceYearly().toPlainString(), p.maxUsers(), p.maxOutlets(),
        p.id().equals(s.planId()), p.id().equals(s.pendingPlanId()))).toList();
  }

  @Override @Transactional(readOnly = true) public java.util.List<PublicPlanView> publicPlans() {
    java.util.function.Predicate<java.math.BigDecimal> set = v -> v != null && v.signum() > 0;
    return plans.activePlans().stream().filter(p -> set.test(p.priceMonthly()) || set.test(p.priceQuarterly()) || set.test(p.priceYearly()))
        .map(p -> new PublicPlanView(p.name(), p.priceMonthly().toPlainString(), p.priceQuarterly().toPlainString(), p.priceYearly().toPlainString(), p.trialDays(), p.maxUsers(), p.maxOutlets())).toList();
  }

  @Override @Transactional public void changePlan(UUID tenantId, UUID userId, UUID planId) {
    Sub s = sub(tenantId, true);
    if (effective(s) == Effective.CANCELLED) throw ApiException.conflict("SUBSCRIPTION_CANCELLED", "This subscription was cancelled. Contact support to restart it.");
    Plan target = plans.findById(planId).filter(Plan::active).orElseThrow(() -> ApiException.notFound("Plan"));
    boolean undo = target.id().equals(s.planId());
    if (undo && s.pendingPlanId() == null) return;
    if (!undo && target.id().equals(s.pendingPlanId())) return;
    if (!undo) {
      if (target.priceMonthly().signum() <= 0 || target.priceYearly().signum() <= 0) throw ApiException.conflict("PRICING_NOT_SET", "That plan has no price yet. Please contact support.");
      limits.checkCanSwitchTo(tenantId, target);
    }
    // an invoice already priced on the old choice must not outlive it
    var open = lockOpenInvoice(tenantId);
    if (open.isPresent()) {
      if (claims.findPending(open.get().id()).isPresent()) throw ApiException.conflict("CLAIM_PENDING", "Your payment is waiting for confirmation. You can change the plan after it is confirmed or rejected.");
      invoices.voidInvoice(open.get().id(), "Plan changed");
    }
    if (undo) { subs.setPendingPlan(s.id(), null); audit.record(AuditEvent.tenantUser(tenantId, userId, "PLAN_CHANGE_UNDONE", "subscription", s.id(), Map.of())); return; }
    subs.setPendingPlan(s.id(), target.id());
    audit.record(AuditEvent.tenantUser(tenantId, userId, "PLAN_CHANGE_REQUESTED", "subscription", s.id(), Map.of("plan", target.name())));
  }

  @Override @Transactional public InvoiceView requestInvoice(UUID tenantId, UUID userId, String cycle) {
    return issue(tenantId, cycle, inv -> AuditEvent.tenantUser(tenantId, userId, "INVOICE_ISSUED", "subscription_invoice", inv.id(), Map.of("number", inv.number(), "total", inv.total().toPlainString())));
  }
  @Override @Transactional public InvoiceView issueInvoiceForPlatform(UUID tenantId, UUID adminId, String cycle) {
    return issue(tenantId, cycle, inv -> AuditEvent.platformUser(tenantId, adminId, "INVOICE_ISSUED", "subscription_invoice", inv.id(), Map.of("number", inv.number(), "total", inv.total().toPlainString()), "manual invoice"));
  }
  private InvoiceView issue(UUID tenantId, String cycle, java.util.function.Function<Invoice, AuditEvent> auditOf) {
    Sub s = sub(tenantId, true); Plan p = billedPlan(s, plans.findById(s.planId()).orElseThrow(() -> ApiException.notFound("Plan")));
    Instant now = clock.instant(); Effective e = effective(s);
    if (e == Effective.CANCELLED) throw ApiException.conflict("SUBSCRIPTION_CANCELLED", "This subscription was cancelled. Contact support to restart it.");
    BigDecimal price = p.price(cycle);
    if (price.signum() <= 0) throw ApiException.conflict("PRICING_NOT_SET", "Pricing is not available yet. Please contact support.");

    Instant start; Instant anchor; int k;
    boolean reanchor = s.anchor() == null || !cycle.equals(s.cycle()) || e == Effective.TRIALING || e == Effective.SUSPENDED;
    switch (e) {
      case TRIALING -> start = s.trialEndsAt();
      case SUSPENDED -> start = now;
      case ACTIVE -> {
        if (!renewalAvailable(s, e, now))
          throw ApiException.conflict("TOO_EARLY", "You can renew in the last " + intSetting("invoice_lead_days", 7) + " days of your current period.");
        start = s.periodEnd();
      }
      // PAST_DUE: the paid period ended (or, for a first payment after a trial that just ended, the trial did); either way the new period starts where coverage stopped
      default -> start = s.periodEnd() != null ? s.periodEnd() : s.trialEndsAt();
    }
    if (reanchor) { anchor = start; k = 0; } else { anchor = s.anchor(); k = s.periodNumber() + 1; }
    Instant periodStart = reanchor ? start : SubscriptionPolicy.addCycles(anchor, cycle, k);
    Instant periodEnd = SubscriptionPolicy.addCycles(anchor, cycle, k + 1);

    var open = lockOpenInvoice(tenantId);
    if (open.isPresent()) {
      Invoice o = open.get();
      boolean same = o.cycle().equals(cycle) && (e == Effective.SUSPENDED || (o.periodStart().equals(periodStart) && o.periodEnd().equals(periodEnd)));
      if (same || claims.findPending(o.id()).isPresent()) return invoiceView(o);
      invoices.voidInvoice(o.id(), "Replaced by a new invoice");
    }
    BigDecimal pct = new BigDecimal(settings.get("invoice_tax_percent", "0"));
    BigDecimal tax = price.multiply(pct).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
    Invoice inv = invoices.create(s, p.name(), cycle, periodStart, periodEnd, price, settings.get("invoice_tax_label", "GST"), pct, tax, periodStart.isBefore(now) ? now : periodStart);
    audit.record(auditOf.apply(inv));
    return invoiceView(inv);
  }

  @Override @Transactional(readOnly = true) public java.util.List<InvoiceDetail> invoices(UUID tenantId) {
    return invoices.listByTenant(tenantId).stream().map(i -> new InvoiceDetail(i.id(), i.number(), i.planName(), i.cycle(), i.periodStart(), i.periodEnd(), i.amountBeforeTax().toPlainString(), i.taxLabel(),
        i.taxPercent().toPlainString(), i.taxAmount().toPlainString(), i.total().toPlainString(), i.currency(), i.status(), i.dueAt())).toList();
  }

  @Override @Transactional public void cancel(UUID tenantId, UUID userId) {
    Sub s = sub(tenantId, true); Effective e = effective(s);
    if (e == Effective.TRIALING) throw ApiException.conflict("TRIAL_NOTHING_TO_CANCEL", "You are on the free trial. It simply ends on its last day; nothing will be charged.");
    if (e != Effective.ACTIVE && e != Effective.PAST_DUE) throw ApiException.conflict("NOT_CANCELLABLE", "There is no active plan to cancel.");
    if (s.cancelAtPeriodEnd()) return;
    subs.setCancelAtPeriodEnd(s.id(), true);
    audit.record(AuditEvent.tenantUser(tenantId, userId, "SUBSCRIPTION_CANCEL_REQUESTED", "subscription", s.id(), Map.of("accessUntil", String.valueOf(s.periodEnd()))));
  }

  @Override @Transactional public void resume(UUID tenantId, UUID userId) {
    Sub s = sub(tenantId, true);
    if (!s.cancelAtPeriodEnd()) return;
    if (effective(s) == Effective.CANCELLED) throw ApiException.conflict("SUBSCRIPTION_CANCELLED", "This plan has already ended. Choose a plan and pay to start again.");
    subs.setCancelAtPeriodEnd(s.id(), false);
    audit.record(AuditEvent.tenantUser(tenantId, userId, "SUBSCRIPTION_RESUMED", "subscription", s.id(), Map.of()));
  }

  @Override @Transactional public ClaimView submitClaim(UUID tenantId, UUID userId, UUID invoiceId, String utr) {
    Invoice inv = invoices.findInvoice(invoiceId, true).filter(i -> i.tenantId().equals(tenantId)).orElseThrow(() -> ApiException.notFound("Invoice"));
    if (!"DUE".equals(inv.status())) throw ApiException.conflict("INVOICE_NOT_DUE", "This invoice is not waiting for payment");
    if (claims.findPending(invoiceId).isPresent()) throw ApiException.conflict("CLAIM_PENDING", "Your payment is already waiting for confirmation");
    try {
      var c = claims.create(tenantId, invoiceId, utr.trim().toUpperCase(), userId);
      notifications.emailPlatformAdmins(tenantId, "PAYMENT_CLAIM_ADMIN_ALERT", Map.of("invoice", inv.number(), "amount", inv.total().toPlainString(), "utr", c.utr(), "submittedAt", app.galla.notify.EmailTemplates.when(clock.instant())), "claim-alert:" + c.id());
      audit.record(AuditEvent.tenantUser(tenantId, userId, "PAYMENT_CLAIMED", "payment_claim", c.id(), Map.of("invoice", inv.number(), "utr", c.utr())));
      return new ClaimView(c.id(), c.utr(), c.status(), c.createdAt(), c.reviewNote());
    } catch (DuplicateKeyException e) { throw ApiException.conflict("UTR_ALREADY_USED", "This reference number was already submitted"); }
  }

  @Override @Transactional(readOnly = true) public Access access(UUID tenantId) {
    var s = subs.findByTenant(tenantId, false);
    if (s.isEmpty()) return new Access(false, "SUSPENDED", false);
    Effective e = effective(s.get());
    return new Access(e.fullAccess(), e.name(), "READ_ONLY".equals(settings.get("expired_access_mode", "LOCKED")));
  }
}
