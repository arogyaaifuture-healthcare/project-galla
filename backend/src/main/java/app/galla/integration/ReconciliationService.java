package app.galla.integration;
import app.galla.integration.ReconDtos.*;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface ReconciliationService {
  /** Records what the platform reported or the owner typed for an accepted order. Nothing else is derived from it. */
  SettlementView settle(UUID tenantId, UUID userId, UUID externalOrderId, SettlementIn in);
  PayoutView addPayout(UUID tenantId, UUID userId, PayoutIn in);
  List<PayoutView> payouts(UUID tenantId, UUID accountId);
  /** Orders against payouts for one store and period (at most 92 days). */
  Report report(UUID tenantId, UUID accountId, LocalDate from, LocalDate to);
  /** The same report as a spreadsheet file. */
  String csv(UUID tenantId, UUID accountId, LocalDate from, LocalDate to);
}
