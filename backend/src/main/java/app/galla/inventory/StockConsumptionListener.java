package app.galla.inventory;

import app.galla.common.BillEvents.BillPaid;
import app.galla.common.BillEvents.BillVoided;
import app.galla.common.BillEvents.CreditNoteIssued;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Hooks stock deduction onto billing events. Runs in the same transaction as the bill, inside a savepoint. */
@Component
class StockConsumptionListener {
  private final ConsumptionService svc;
  StockConsumptionListener(ConsumptionService svc) { this.svc = svc; }
  @EventListener void paid(BillPaid e) { svc.onPaid(e.tenantId(), e.billId(), e.source()); }
  @EventListener void voided(BillVoided e) { svc.onVoid(e.tenantId(), e.billId()); }
  @EventListener void creditNote(CreditNoteIssued e) { svc.onCreditNote(e.tenantId(), e.billId(), e.creditNoteId()); }
}
