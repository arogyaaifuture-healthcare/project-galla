package app.galla.inventory;

import app.galla.inventory.InventoryRepository.Level;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Storage port for automatic stock deduction when a bill is paid. */
public interface ConsumptionRepository {
  record BillFacts(UUID tenant, UUID outlet, String status, LocalDate businessDate, Instant billedAt) {}
  record BillLine(UUID lineId, BigDecimal quantity, BigDecimal net, UUID menuItemId, UUID variantId, List<UUID> modifierIds) {}
  record Existing(UUID id, String status) {}
  record Sale(UUID movementId, UUID item, BigDecimal quantity, BigDecimal unitCost, BigDecimal reversed) {}
  record Skip(UUID menuItemId, UUID variantId, BigDecimal quantity, BigDecimal net, String reason) {}

  Optional<BillFacts> bill(UUID bill);
  List<BillLine> billLines(UUID bill);
  Optional<Existing> consumption(UUID bill);
  /** Null when this bill already has a consumption row (another thread or a retry got there first). */
  UUID createConsumption(UUID tenant, UUID outlet, UUID bill, LocalDate date, String source, BigDecimal covered, BigDecimal uncovered, Instant at);
  void addSkip(UUID consumption, Skip s);
  /** Locks the stock level row so the cost we read is the cost the database will check. */
  Level lockLevel(UUID tenant, UUID outlet, UUID item);
  boolean isTracked(UUID tenant, UUID item);
  void sale(UUID tenant, UUID outlet, UUID item, BigDecimal qtyNegative, BigDecimal unitCost, String basis, Instant at, LocalDate date, UUID consumption, UUID bill, String dedupe);
  void reversal(UUID tenant, UUID outlet, UUID item, BigDecimal qtyPositive, BigDecimal unitCost, Instant at, LocalDate date, UUID reverses, String refType, UUID refId, String dedupe);
  List<Sale> sales(UUID consumption);
  void setStatus(UUID consumption, String status);
  /** Per bill line, how much was credited back with restock switched on. */
  Map<UUID, BigDecimal> restockLines(UUID creditNote);
  Optional<BillLine> billLine(UUID billLineId);
  List<UUID> paidBillsWithoutConsumption(UUID tenant, UUID outlet, int limit);
}
