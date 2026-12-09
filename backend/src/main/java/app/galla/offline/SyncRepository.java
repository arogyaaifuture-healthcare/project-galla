package app.galla.offline;
import app.galla.offline.SyncDtos.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Port: the record of what terminals pushed, and the writes that apply an offline order. Every method is tenant-scoped. */
public interface SyncRepository {
  record StoredCommand(UUID id, UUID commandId, String payloadHash, String status, String resultJson, String errorCode, UUID deviceId, long deviceSeq) {}
  record MenuNow(boolean active, BigDecimal basePrice, BigDecimal variantPrice) {}
  record ActiveOrder(UUID id, Instant clientCreatedAt) {}
  record BillTotals(BigDecimal grandTotal, BigDecimal paid) {}

  // ---- commands
  Optional<StoredCommand> command(UUID tenant, UUID commandId);
  Optional<StoredCommand> commandById(UUID tenant, UUID id);
  /** Throws {@link org.springframework.dao.DuplicateKeyException} when the terminal already used this deviceSeq. */
  UUID insertCommand(UUID tenant, UUID outlet, UUID device, CommandIn in, String hash, String payloadJson, String status, String errorCode);
  void finishCommand(UUID id, String status, String resultJson, String errorCode, Instant at);
  /** Keeps the rejected payload; used when applying failed and the first attempt was rolled back. */
  void rejectStored(UUID tenant, UUID outlet, UUID device, CommandIn in, String hash, String payloadJson, String errorCode);
  List<CommandView> commands(UUID tenant, UUID outlet, String status);
  Optional<String> payloadOf(UUID tenant, UUID id);

  // ---- applying an order (all inside one transaction opened by the service)
  void lockAggregate(UUID id);
  Optional<UUID> orderTenant(UUID orderId);
  Optional<Integer> serverOrderNo(UUID tenant, UUID order);
  boolean tableInOutlet(UUID tenant, UUID outlet, UUID table);
  int insertOrder(UUID tenant, UUID outlet, UUID device, UUID openedBy, OrderDoc o);
  Optional<ActiveOrder> otherActiveOrderOnTable(UUID tenant, UUID table, UUID except);
  void flagAttention(UUID tenant, UUID order, String reason);
  Set<UUID> itemIds(UUID tenant, UUID order);
  void insertItem(UUID tenant, UUID order, ItemDoc i);
  Set<UUID> kotIds(UUID tenant, UUID order);
  void insertKot(UUID tenant, UUID outlet, UUID device, UUID by, UUID order, LocalDate date, KotDoc k);
  void assignKot(UUID tenant, UUID item, UUID kot);
  Set<UUID> billIds(UUID tenant, UUID order);
  void insertBill(UUID tenant, UUID outlet, UUID device, UUID order, UUID generatedBy, BillDoc b);
  Set<UUID> paymentIds(UUID tenant, UUID bill);
  void insertPayment(UUID tenant, UUID outlet, UUID device, UUID bill, UUID by, PaymentDoc p);
  /** Sets the bill's paid amount from its successful payments and marks it PAID when covered. */
  BillTotals settleBill(UUID tenant, UUID bill, Instant lastPaymentAt);
  void recomputeOrderStatus(UUID tenant, UUID order, Instant at);
  boolean userInTenant(UUID tenant, UUID user);
  Optional<MenuNow> menuNow(UUID tenant, UUID outlet, UUID menuItem, UUID variant);
  void insertConflict(UUID tenant, UUID outlet, UUID device, UUID command, UUID order, UUID bill, String type, String severity, String detailsJson);

  // ---- conflicts
  List<ConflictView> conflicts(UUID tenant, UUID outlet, String status);
  boolean resolveConflict(UUID tenant, UUID id, UUID by, String note, Instant at);
  boolean conflictExists(UUID tenant, UUID id);
}
