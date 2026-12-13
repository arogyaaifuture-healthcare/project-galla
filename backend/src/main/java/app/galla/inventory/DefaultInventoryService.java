package app.galla.inventory;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.common.BusinessDate;
import app.galla.inventory.InventoryDtos.*;
import app.galla.inventory.InventoryRepository.Level;
import app.galla.inventory.InventoryRepository.Movement;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultInventoryService implements InventoryService {
  private final InventoryRepository repo; private final AuditLog audit; private final Clock clock;
  DefaultInventoryService(InventoryRepository repo, AuditLog audit, Clock clock) { this.repo = repo; this.audit = audit; this.clock = clock; }

  private static ApiException bad(String code, String msg) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, msg); }
  private static ApiException dup(String what) { return ApiException.conflict("DUPLICATE", "That " + what + " already exists. Use a different name or code."); }

  @Override public List<UnitView> units() { return repo.units(); }
  @Override public List<CategoryView> categories(UUID t) { return repo.categories(t); }
  @Override @Transactional public CategoryView addCategory(UUID t, UUID user, CategoryIn in) {
    try {
      var c = repo.insertCategory(t, in.name().trim(), in.sortOrder() == null ? 0 : in.sortOrder());
      audit.record(AuditEvent.tenantUser(t, user, "STOCK_CATEGORY_CREATED", "stock_category", c.id(), Map.of("name", c.name())));
      return c;
    } catch (DuplicateKeyException e) { throw dup("category"); }
  }
  @Override @Transactional public CategoryView changeCategory(UUID t, UUID user, UUID id, CategoryPatch p) {
    try { if (!repo.updateCategory(t, id, p)) throw ApiException.notFound("Category"); } catch (DuplicateKeyException e) { throw dup("category"); }
    audit.record(AuditEvent.tenantUser(t, user, "STOCK_CATEGORY_CHANGED", "stock_category", id, Map.of()));
    return repo.categories(t).stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow(() -> ApiException.notFound("Category"));
  }

  @Override public List<VendorView> vendors(UUID t) { return repo.vendors(t); }
  @Override @Transactional public VendorView addVendor(UUID t, UUID user, VendorIn in) {
    try {
      var v = repo.insertVendor(t, in);
      audit.record(AuditEvent.tenantUser(t, user, "VENDOR_CREATED", "vendor", v.id(), Map.of("name", v.name())));
      return v;
    } catch (DuplicateKeyException e) { throw dup("vendor"); }
  }
  @Override @Transactional public VendorView changeVendor(UUID t, UUID user, UUID id, VendorPatch p) {
    try { if (!repo.updateVendor(t, id, p)) throw ApiException.notFound("Vendor"); } catch (DuplicateKeyException e) { throw dup("vendor"); }
    audit.record(AuditEvent.tenantUser(t, user, "VENDOR_CHANGED", "vendor", id, Map.of()));
    return repo.vendors(t).stream().filter(v -> v.id().equals(id)).findFirst().orElseThrow(() -> ApiException.notFound("Vendor"));
  }

  private void requireOutlet(UUID t, UUID outlet) { if (!repo.outletExists(t, outlet)) throw ApiException.notFound("Outlet"); }
  @Override public List<StockRow> items(UUID t, UUID outlet, String q, boolean low, boolean inactive) { requireOutlet(t, outlet); return repo.rows(t, outlet, q, low, inactive); }
  @Override public Summary summary(UUID t, UUID outlet) {
    requireOutlet(t, outlet);
    var all = repo.rows(t, outlet, null, false, false);
    var low = all.stream().filter(StockRow::low).toList();
    var value = all.stream().filter(StockRow::trackStock).map(StockRow::value).reduce(BigDecimal.ZERO, BigDecimal::add);
    return new Summary(all.size(), low.size(), (int) all.stream().filter(StockRow::negative).count(), value, low.stream().limit(20).toList());
  }

  @Override @Transactional public UUID addItem(UUID t, UUID user, ItemIn in) {
    var base = repo.unit(in.baseUnit()).orElseThrow(() -> bad("UNIT_UNKNOWN", "Unknown unit " + in.baseUnit()));
    var purchase = repo.unit(in.purchaseUnit()).orElseThrow(() -> bad("UNIT_UNKNOWN", "Unknown unit " + in.purchaseUnit()));
    BigDecimal toBase;
    if ("PACK".equals(purchase.family())) {
      if (in.purchaseToBase() == null) throw bad("PACK_SIZE_REQUIRED", "Say how many " + in.baseUnit() + " are in one " + purchase.code() + ".");
      toBase = in.purchaseToBase();
    } else {
      if (!purchase.family().equals(base.family())) throw bad("UNIT_FAMILY_MISMATCH", "You cannot buy in " + purchase.code() + " and count in " + base.code() + ". Pick units of the same kind, or a pack size.");
      toBase = purchase.factorToBase();
      if (in.purchaseToBase() != null && in.purchaseToBase().compareTo(toBase) != 0) throw bad("UNIT_FACTOR_MISMATCH", "One " + purchase.code() + " is exactly " + toBase.stripTrailingZeros().toPlainString() + " " + base.code() + ".");
    }
    if (in.parLevel() != null && in.reorderLevel() != null && in.parLevel().compareTo(in.reorderLevel()) < 0) throw bad("PAR_BELOW_REORDER", "The full-stock level cannot be below the reorder level.");
    if (in.categoryId() != null && !repo.categoryExists(t, in.categoryId())) throw ApiException.notFound("Category");
    if (in.vendorId() != null && !repo.vendorExists(t, in.vendorId())) throw ApiException.notFound("Vendor");
    try {
      var id = repo.insertItem(t, in, in.itemKind() == null ? "RAW" : in.itemKind(), toBase, in.trackStock() == null || in.trackStock());
      audit.record(AuditEvent.tenantUser(t, user, "STOCK_ITEM_CREATED", "stock_item", id, Map.of("name", in.name().trim())));
      return id;
    } catch (DuplicateKeyException e) { throw dup("item name, code or barcode"); }
  }
  @Override @Transactional public void changeItem(UUID t, UUID user, UUID id, ItemPatch p) {
    var it = repo.item(t, id).orElseThrow(() -> ApiException.notFound("Stock item"));
    if (p.categoryId() != null && !repo.categoryExists(t, p.categoryId())) throw ApiException.notFound("Category");
    if (p.vendorId() != null && !repo.vendorExists(t, p.vendorId())) throw ApiException.notFound("Vendor");
    if (p.parLevel() != null && p.reorderLevel() != null && p.parLevel().compareTo(p.reorderLevel()) < 0) throw bad("PAR_BELOW_REORDER", "The full-stock level cannot be below the reorder level.");
    try { repo.updateItem(t, it.id(), p); } catch (DuplicateKeyException e) { throw dup("item name, code or barcode"); }
    catch (DataIntegrityViolationException e) { throw bad("PAR_BELOW_REORDER", "The full-stock level cannot be below the reorder level."); }
    audit.record(AuditEvent.tenantUser(t, user, "STOCK_ITEM_CHANGED", "stock_item", id, Map.of()));
  }

  /** Quantity in the unit the person typed, turned into the item's base unit. {@code factor} is base units per typed unit. */
  private record Qty(BigDecimal base, BigDecimal factor) {}
  private Qty toBase(InventoryRepository.Item it, BigDecimal qty, String unitCode) {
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
    if (b.signum() == 0) throw bad("QUANTITY_TOO_SMALL", "That quantity is too small to record.");
    return new Qty(b, factor);
  }
  private InventoryRepository.Item trackedItem(UUID t, UUID id) {
    var it = repo.item(t, id).orElseThrow(() -> ApiException.notFound("Stock item"));
    if (!it.active()) throw ApiException.conflict("ITEM_INACTIVE", it.name() + " is switched off. Switch it on first.");
    if (!it.trackStock()) throw ApiException.conflict("ITEM_NOT_TRACKED", it.name() + " is not tracked for stock.");
    return it;
  }
  private record Cost(String basis, BigDecimal unit) {}
  /** Same rule as the database trigger: what an outflow is valued at. */
  private static Cost outflowCost(Level lv) {
    if (lv.onHand().signum() > 0 && lv.avgCostKnown()) return new Cost("AVERAGE", lv.avgCost());
    if (lv.lastPurchaseCost() != null) return new Cost("LAST_PURCHASE", lv.lastPurchaseCost());
    return new Cost("UNKNOWN", BigDecimal.ZERO);
  }
  private UUID insert(UUID t, UUID user, UUID outlet, UUID item, String kind, BigDecimal qty, Cost cost, String reason, String note, String refType, UUID refId) {
    var clk = repo.clock(t, outlet); var now = clock.instant();
    try {
      var id = UUID.randomUUID();
      repo.insertMovement(new Movement(id, t, outlet, item, kind, qty, cost.unit(), cost.basis(), now, BusinessDate.of(now, clk.timezone(), clk.dayStartHour()), user, reason, note, refType, refId, "MAN:" + id));
      return id;
    } catch (DataIntegrityViolationException e) {
      var m = String.valueOf(e.getMostSpecificCause().getMessage());
      if (m.contains("NEGATIVE_STOCK_BLOCKED")) throw ApiException.conflict("NEGATIVE_STOCK_BLOCKED", "There is not enough stock, and this outlet does not allow stock to go below zero.");
      if (m.contains("COST_BASIS_MISMATCH")) throw ApiException.conflict("STOCK_CHANGED", "Stock changed while you were saving. Please try again.");
      throw e;
    }
  }
  private StockRow back(UUID t, UUID outlet, UUID item) { return repo.row(t, outlet, item).orElseThrow(() -> ApiException.notFound("Stock item")); }

  @Override @Transactional public StockRow opening(UUID t, UUID user, OpeningIn in) {
    requireOutlet(t, in.outletId());
    var it = trackedItem(t, in.stockItemId()); var q = toBase(it, in.quantity(), in.unit());
    repo.lockLevel(t, in.outletId(), it.id());
    if (repo.hasMovements(in.outletId(), it.id())) throw ApiException.conflict("OPENING_ALREADY_SET", "This item already has stock records. To correct the quantity, use Adjust stock.");
    var unitCost = in.unitPrice().divide(q.factor(), 6, RoundingMode.HALF_UP);
    insert(t, user, in.outletId(), it.id(), "OPENING", q.base(), new Cost("ACTUAL", unitCost), null, null, null, null);
    audit.record(AuditEvent.tenantUser(t, user, "STOCK_OPENING", "stock_item", it.id(), Map.of("quantity", q.base().toPlainString(), "outlet", in.outletId().toString())));
    return back(t, in.outletId(), it.id());
  }

  private StockRow outflow(UUID t, UUID user, String role, UUID outlet, UUID itemId, BigDecimal qty, String unit, String kind, String reason, String note, String auditAction) {
    requireOutlet(t, outlet);
    if ("OTHER".equals(reason) && (note == null || note.isBlank())) throw bad("NOTE_REQUIRED", "Write a short note when the reason is Other.");
    var it = trackedItem(t, itemId); var q = toBase(it, qty.abs(), unit);
    var lv = repo.lockLevel(t, outlet, it.id());
    var cost = outflowCost(lv);
    var value = q.base().multiply(cost.unit()).setScale(2, RoundingMode.HALF_UP);
    var needs = value.compareTo(repo.settings(t, outlet).wastageApprovalThreshold()) > 0;
    boolean boss = "OWNER".equals(role) || "MANAGER".equals(role);
    if (needs && !boss) throw new ApiException(HttpStatus.FORBIDDEN, "APPROVAL_REQUIRED", "This is worth " + value.toPlainString() + ", above the limit for your role. Ask an owner or manager to record it.");
    var adjId = UUID.randomUUID();
    var mv = q.base().negate();
    var movementId = insert(t, user, outlet, it.id(), kind, mv, cost, reason, note, "ADJUSTMENT", adjId);
    repo.insertAdjustment(adjId, t, outlet, repo.nextNumber(outlet, "ADJ"), "WASTAGE".equals(kind) ? "WASTAGE" : "ADJUSTMENT", it.id(), mv, reason, note, value, needs, needs ? user : null, movementId, user);
    audit.record(AuditEvent.tenantUser(t, user, auditAction, "stock_item", it.id(), Map.of("quantity", mv.toPlainString(), "reason", reason, "value", value.toPlainString())));
    return back(t, outlet, it.id());
  }

  @Override @Transactional public StockRow wastage(UUID t, UUID user, String role, WastageIn in) {
    return outflow(t, user, role, in.outletId(), in.stockItemId(), in.quantity(), in.unit(), "WASTAGE", in.reasonCode(), in.note(), "STOCK_WASTAGE");
  }

  @Override @Transactional public StockRow adjust(UUID t, UUID user, String role, AdjustIn in) {
    if (in.quantity().signum() == 0) throw bad("QUANTITY_REQUIRED", "Enter a quantity above or below zero.");
    if (in.quantity().signum() < 0) return outflow(t, user, role, in.outletId(), in.stockItemId(), in.quantity(), in.unit(), "ADJUSTMENT", in.reasonCode(), in.note(), "STOCK_ADJUSTED");
    requireOutlet(t, in.outletId());
    if ("OTHER".equals(in.reasonCode()) && (in.note() == null || in.note().isBlank())) throw bad("NOTE_REQUIRED", "Write a short note when the reason is Other.");
    var it = trackedItem(t, in.stockItemId()); var q = toBase(it, in.quantity(), in.unit());
    var lv = repo.lockLevel(t, in.outletId(), it.id());      // found stock enters at the current average: a count can never invent a price
    var adjId = UUID.randomUUID();
    var movementId = insert(t, user, in.outletId(), it.id(), "ADJUSTMENT", q.base(), new Cost("AVERAGE", lv.avgCost()), in.reasonCode(), in.note(), "ADJUSTMENT", adjId);
    var value = q.base().multiply(lv.avgCost()).setScale(2, RoundingMode.HALF_UP);
    repo.insertAdjustment(adjId, t, in.outletId(), repo.nextNumber(in.outletId(), "ADJ"), "ADJUSTMENT", it.id(), q.base(), in.reasonCode(), in.note(), value, false, null, movementId, user);
    audit.record(AuditEvent.tenantUser(t, user, "STOCK_ADJUSTED", "stock_item", it.id(), Map.of("quantity", q.base().toPlainString(), "reason", in.reasonCode(), "value", value.toPlainString())));
    return back(t, in.outletId(), it.id());
  }

  @Override public List<AdjustmentView> adjustments(UUID t, UUID outlet) { requireOutlet(t, outlet); return repo.adjustments(t, outlet, 100); }
  @Override public List<MovementView> movements(UUID t, UUID outlet, UUID item) { requireOutlet(t, outlet); repo.item(t, item).orElseThrow(() -> ApiException.notFound("Stock item")); return repo.movements(t, outlet, item, 100); }
  @Override public SettingsView settings(UUID t, UUID outlet) { requireOutlet(t, outlet); return repo.settings(t, outlet); }
  @Override @Transactional public SettingsView saveSettings(UUID t, UUID user, UUID outlet, SettingsIn in) {
    requireOutlet(t, outlet); repo.saveSettings(t, outlet, in);
    audit.record(AuditEvent.tenantUser(t, user, "INVENTORY_SETTINGS_CHANGED", "outlet", outlet, Map.of("policy", in.negativeStockPolicy(), "threshold", in.wastageApprovalThreshold().toPlainString())));
    return repo.settings(t, outlet);
  }
}
