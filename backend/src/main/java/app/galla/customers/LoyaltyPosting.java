package app.galla.customers;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.BillEvents.BillPaid;
import app.galla.common.BillEvents.BillVoided;
import app.galla.common.BillEvents.CreditNoteIssued;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Points and account entries that follow a bill: earn when it is paid, take back when it is voided or refunded.
 * Each runs in a savepoint, so a problem here is logged and never stops the bill.
 */
@Component
class LoyaltyPosting {
  private static final Logger LOG = LoggerFactory.getLogger(LoyaltyPosting.class);
  private final CustomerRepository repo; private final AuditLog audit; private final Clock clock; private final TransactionTemplate nested;
  LoyaltyPosting(CustomerRepository repo, AuditLog audit, Clock clock, PlatformTransactionManager tm) {
    this.repo = repo; this.audit = audit; this.clock = clock;
    this.nested = new TransactionTemplate(tm);
    this.nested.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
  }

  private void safely(UUID tenant, UUID bill, String what, Runnable r) {
    try { nested.executeWithoutResult(s -> r.run()); }
    catch (RuntimeException e) {
      LOG.warn("Customer {} failed for bill {}: {}", what, bill, e.toString());
      try { audit.record(AuditEvent.system(tenant, "CUSTOMER_POSTING_FAILED", "bill", bill, Map.of("stage", what, "error", String.valueOf(e.getMessage())))); }
      catch (RuntimeException ignored) { LOG.warn("Could not audit the customer failure for bill {}", bill); }
    }
  }

  @EventListener void paid(BillPaid e) { safely(e.tenantId(), e.billId(), "points earn", () -> earn(e.tenantId(), e.billId())); }
  @EventListener void voided(BillVoided e) { safely(e.tenantId(), e.billId(), "void reversal", () -> reverseAll(e.tenantId(), e.billId())); }
  @EventListener void creditNote(CreditNoteIssued e) { safely(e.tenantId(), e.billId(), "refund reversal", () -> reverseSome(e.tenantId(), e.billId(), e.creditNoteId())); }

  private void earn(UUID t, UUID bill) {
    var f = repo.bill(t, bill).orElse(null);
    if (f == null || f.customerId() == null || !"PAID".equals(f.status()) || repo.billPoints(bill, "EARN") != 0) return;
    var prog = repo.program(t).filter(CustomerDtos.LoyaltyView::enabled).orElse(null);
    if (prog == null) return;
    var base = "TAXABLE_VALUE".equals(prog.earnOn()) ? f.subtotal().subtract(f.discount()) : f.grandTotal().subtract(repo.billLoyaltyAmount(bill));
    int pts = base.signum() <= 0 ? 0 : base.divide(prog.spendPerPoint(), 0, RoundingMode.DOWN).intValue();
    if (pts <= 0) return;
    var now = clock.instant();
    repo.pointsEntry(t, f.customerId(), f.outletId(), "EARN", pts, bill, null, prog.expiryDays() == null ? null : now.plus(prog.expiryDays(), ChronoUnit.DAYS), null, f.actor());
  }

  private void reverseAll(UUID t, UUID bill) {
    var f = repo.bill(t, bill).orElse(null);
    if (f == null || f.customerId() == null) return;
    int earned = repo.billPoints(bill, "EARN", "REVERSE_EARN");
    if (earned > 0) repo.pointsEntry(t, f.customerId(), f.outletId(), "REVERSE_EARN", -earned, bill, null, null, null, f.actor());
    int spent = repo.billPoints(bill, "REDEEM", "RESTORE_REDEEM");
    if (spent < 0) repo.pointsEntry(t, f.customerId(), f.outletId(), "RESTORE_REDEEM", -spent, bill, null, null, null, f.actor());
    var owed = repo.billLedger(bill, "CHARGE", "CREDIT_NOTE", "ADJUSTMENT");
    if (owed.signum() > 0) repo.ledgerEntry(t, f.customerId(), f.outletId(), "ADJUSTMENT", owed.negate(), bill, null, null, null, null, "Bill " + f.billNumber() + " was voided", null, f.businessDate(), f.actor());
  }

  private void reverseSome(UUID t, UUID bill, UUID cn) {
    var f = repo.bill(t, bill).orElse(null); var note = repo.creditNote(t, cn).orElse(null);
    if (f == null || note == null || f.customerId() == null || f.grandTotal().signum() <= 0) return;
    var share = note.total().divide(f.grandTotal(), 6, RoundingMode.HALF_UP).min(BigDecimal.ONE);
    int earned = repo.billPoints(bill, "EARN"), left = repo.billPoints(bill, "EARN", "REVERSE_EARN");
    int pts = Math.min(left, BigDecimal.valueOf(earned).multiply(share).setScale(0, RoundingMode.DOWN).intValue());
    if (pts > 0) repo.pointsEntry(t, f.customerId(), f.outletId(), "REVERSE_EARN", -pts, bill, cn, null, null, note.by());
    var owed = repo.billLedger(bill, "CHARGE", "CREDIT_NOTE", "ADJUSTMENT");
    var credit = owed.min(note.total());
    if (credit.signum() > 0) repo.ledgerEntry(t, f.customerId(), f.outletId(), "CREDIT_NOTE", credit.negate(), bill, null, cn, null, null, null, null, f.businessDate(), note.by());
  }
}
