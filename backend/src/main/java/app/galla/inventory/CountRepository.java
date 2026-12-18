package app.galla.inventory;

import app.galla.inventory.CountDtos.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Storage port for stock counts and the stock reports. */
public interface CountRepository {
  record Head(UUID id, UUID outletId, String number, String status, String scope, boolean blind, Instant startedAt, UUID submittedBy, Instant submittedAt, Instant approvedAt) {}
  void insertCount(UUID id, UUID tenant, UUID outlet, String number, String scope, UUID category, boolean blind, UUID by, Instant now);
  /** Freezes the system quantity and average cost of every tracked, active item in scope. Returns how many items. */
  int freeze(UUID count, UUID tenant, UUID outlet, String scope, UUID category, List<UUID> items);
  Optional<Head> head(UUID tenant, UUID id, boolean lock);
  List<CountLineView> lines(UUID tenant, UUID count, UUID outlet, Instant since);
  List<CountRow> counts(UUID tenant, UUID outlet, int limit);
  int setCounted(UUID count, UUID item, BigDecimal qtyBase, String note);
  void markSubmitted(UUID id, UUID by, Instant at);
  void markApproved(UUID id, UUID by, Instant at);
  void markCancelled(UUID id);
  boolean categoryExists(UUID tenant, UUID id);
  // reports
  List<WastageRow> wastage(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  List<PurchaseRow> purchases(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  List<ConsumptionRow> consumption(UUID tenant, UUID outlet, LocalDate from, LocalDate to);
  List<DeadStockRow> deadStock(UUID tenant, UUID outlet, int days, Instant now);
}
