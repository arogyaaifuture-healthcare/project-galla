package app.galla.integration;
import app.galla.integration.ReconDtos.ManualRow;
import app.galla.integration.ReconDtos.PayoutView;
import app.galla.integration.ReconDtos.Row;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Port for settlement figures, payouts and the report queries. Every method is scoped to the tenant. */
interface ReconciliationRepository {
  record Account(UUID id, UUID outletId, String displayName, String provider) {}
  record Settled(UUID id, UUID accountId, String externalOrderId, String status) {}
  Optional<Account> account(UUID tenantId, UUID accountId);
  Optional<Settled> order(UUID tenantId, UUID externalOrderId);
  void setSettlement(UUID tenantId, UUID externalOrderId, BigDecimal percent, BigDecimal commission, BigDecimal settlement, UUID by);
  UUID insertPayout(UUID tenantId, Account account, LocalDate from, LocalDate to, BigDecimal amount, String reference, String notes, UUID by);
  Optional<Row> row(UUID tenantId, UUID externalOrderId);
  Optional<PayoutView> payout(UUID tenantId, UUID id);
  List<PayoutView> payouts(UUID tenantId, UUID accountId);
  /** Online orders that became internal orders, with a business date in the range. */
  List<Row> orders(UUID tenantId, UUID accountId, LocalDate from, LocalDate to);
  List<ManualRow> manualOrders(UUID tenantId, Account account, LocalDate from, LocalDate to);
  /** Sum of payouts whose whole period lies inside the range, and how many there are. */
  BigDecimal payoutTotal(UUID tenantId, UUID accountId, LocalDate from, LocalDate to);
  int payoutCount(UUID tenantId, UUID accountId, LocalDate from, LocalDate to);
}
