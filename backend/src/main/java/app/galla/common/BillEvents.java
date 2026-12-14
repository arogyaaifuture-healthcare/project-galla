package app.galla.common;

import java.util.UUID;

/** Things that happened to a bill, announced so other modules (stock) can react without billing knowing about them. */
public final class BillEvents {
  private BillEvents() {}
  /** The bill is now fully paid. {@code source} is BILL_PAID (at the till) or OFFLINE_SYNC. */
  public record BillPaid(UUID tenantId, UUID billId, String source) {}
  public record BillVoided(UUID tenantId, UUID billId) {}
  public record CreditNoteIssued(UUID tenantId, UUID billId, UUID creditNoteId) {}
}
