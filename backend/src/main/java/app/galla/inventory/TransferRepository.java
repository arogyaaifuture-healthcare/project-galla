package app.galla.inventory;

import app.galla.inventory.StockOpsDtos.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Storage port for stock transfers between outlets of one restaurant. Stock itself moves through the ledger (InventoryRepository). */
public interface TransferRepository {
  record Head(UUID id, UUID fromOutlet, UUID toOutlet, String number, String status, String note) {}
  void insert(UUID id, UUID tenant, UUID from, UUID to, String number, String note, UUID by);
  void insertLine(UUID transfer, UUID item, BigDecimal qtySentBase);
  Optional<Head> head(UUID tenant, UUID id, boolean lock);
  XferView view(UUID tenant, UUID id);
  List<XferLineView> lines(UUID transfer);
  List<XferRow> list(UUID tenant, UUID outlet, int limit);
  void markSent(UUID id, UUID by, Instant at);
  void setSentCost(UUID transfer, UUID item, BigDecimal unitCost);
  void markReceived(UUID id, UUID by, Instant at);
  void setReceived(UUID transfer, UUID item, BigDecimal qtyBase, String shortfallReason);
  void markCancelled(UUID id);
}
