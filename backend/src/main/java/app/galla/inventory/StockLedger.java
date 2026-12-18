package app.galla.inventory;

import app.galla.common.ApiException;
import app.galla.common.BusinessDate;
import app.galla.inventory.InventoryRepository.Movement;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;

/** Shared steps for services that move stock: typed quantity to base units, and one ledger line with the database's own rules reported in plain words. */
final class StockLedger {
  private StockLedger() {}

  static ApiException bad(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }

  /** The quantity the person typed, in the item's base unit (g, ml or pcs). A purchase pack (such as a bag) counts only for the item's own purchase unit. */
  static BigDecimal toBase(InventoryRepository repo, InventoryRepository.Item it, BigDecimal qty, String unitCode) {
    var u = repo.unit(unitCode).orElseThrow(() -> bad("UNIT_UNKNOWN", "Unknown unit " + unitCode));
    var base = repo.unit(it.baseUnit()).orElseThrow();
    BigDecimal factor;
    if ("PACK".equals(u.family())) {
      if (!u.code().equals(it.purchaseUnit())) throw bad("UNIT_FAMILY_MISMATCH", it.name() + " is not bought in " + u.code() + ". Use " + it.baseUnit() + " or " + it.purchaseUnit() + ".");
      factor = it.purchaseToBase();
    } else {
      if (!u.family().equals(base.family())) throw bad("UNIT_FAMILY_MISMATCH", it.name() + " is counted in " + it.baseUnit() + ", so " + u.code() + " cannot be used.");
      factor = u.factorToBase();
    }
    var b = qty.multiply(factor).setScale(4, RoundingMode.HALF_UP);
    if (b.signum() == 0) throw bad("QUANTITY_TOO_SMALL", "That quantity of " + it.name() + " is too small to record.");
    return b;
  }

  static InventoryRepository.Item trackedItem(InventoryRepository repo, UUID tenant, UUID id) {
    var it = repo.item(tenant, id).orElseThrow(() -> ApiException.notFound("Stock item"));
    if (!it.active()) throw ApiException.conflict("ITEM_INACTIVE", it.name() + " is switched off. Switch it on first.");
    if (!it.trackStock()) throw ApiException.conflict("ITEM_NOT_TRACKED", it.name() + " is not tracked for stock.");
    return it;
  }

  /** Appends one ledger line. {@code dedupe} makes a repeat of the same step harmless (the database refuses the second line). */
  static void append(InventoryRepository repo, Clock clock, UUID tenant, UUID user, UUID outlet, UUID item, String kind, BigDecimal qty, String basis, BigDecimal unitCost,
      String note, String refType, UUID refId, String dedupe) {
    var clk = repo.clock(tenant, outlet); var now = clock.instant();
    try {
      repo.insertMovement(new Movement(UUID.randomUUID(), tenant, outlet, item, kind, qty, unitCost, basis, now, BusinessDate.of(now, clk.timezone(), clk.dayStartHour()), user, null, note, refType, refId, dedupe));
    } catch (DataIntegrityViolationException e) {
      var m = String.valueOf(e.getMostSpecificCause().getMessage());
      if (m.contains("NEGATIVE_STOCK_BLOCKED")) throw ApiException.conflict("NEGATIVE_STOCK_BLOCKED", "There is not enough stock, and this outlet does not allow stock to go below zero.");
      if (m.contains("COST_BASIS_MISMATCH")) throw ApiException.conflict("STOCK_CHANGED", "Stock changed while you were saving. Please try again.");
      if (m.contains("dedupe_key")) throw ApiException.conflict("ALREADY_DONE", "This step was already recorded.");
      throw e;
    }
  }
}
