package app.galla.guestorder;

import app.galla.guestorder.GuestOrderDtos.*;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Storage port for table QR ordering. */
public interface GuestOrderRepository {
  record TableCtx(UUID tenantId, UUID outletId, UUID tableId, String tableName, boolean tableActive, String outletName, String restaurant, String mode) {}
  record Guest(UUID id, UUID tenantId, UUID outletId, UUID tableId, String status, String guestName, String note, List<LineIn> lines, Instant createdAt, UUID orderId) {}
  record OpenOrder(UUID id, String status) {}

  Optional<TableCtx> byToken(String token);
  Optional<TableCtx> byTable(UUID tenant, UUID table);
  Optional<OpenOrder> openOrder(UUID tenant, UUID table);
  int draftCount(UUID tenant, UUID order);
  int pendingFor(UUID table);
  Optional<UUID> tenantOwner(UUID tenant);
  UUID insert(UUID tenant, UUID outlet, UUID table, String guestName, String note, List<LineIn> lines);
  Optional<Guest> get(UUID id);
  Optional<Guest> lock(UUID tenant, UUID id);
  List<Guest> pending(UUID tenant, UUID outlet);
  boolean decide(UUID id, String status, UUID order, UUID by, String reason);
  Optional<String> mode(UUID tenant, UUID outlet);
  void setMode(UUID tenant, UUID outlet, String mode);
  List<TableQr> tables(UUID tenant, UUID outlet);
  boolean setToken(UUID tenant, UUID table, String token);
  /** Display names for the staff list: item name and size name by id. */
  java.util.Map<UUID, String> itemNames(UUID tenant, java.util.Collection<UUID> ids);
  java.util.Map<UUID, String> variantNames(UUID tenant, java.util.Collection<UUID> ids);
}
