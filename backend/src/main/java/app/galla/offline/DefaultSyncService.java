package app.galla.offline;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.billing.BillCalculator;
import app.galla.billing.BillCalculator.*;
import app.galla.common.ApiException;
import app.galla.offline.BillingPackDtos.TaxPart;
import app.galla.offline.BillingPackRepository.SubscriptionTimes;
import app.galla.offline.DeviceRepository.Ref;
import app.galla.offline.SyncDtos.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Plan 24.6, in the form that fits what a counter does: one command carries a whole order (lines, kitchen tickets, bills, payments).
 * Every part is added by its own id and nothing is ever changed or removed, so sending the same order again, later and with more on it,
 * ends in the same state. A bill that was completed on the counter is never refused for a business reason: it is stored and flagged.
 */
@Service
class DefaultSyncService implements SyncService {
  private static final Logger LOG = LoggerFactory.getLogger(DefaultSyncService.class);
  static final int MAX_BATCH = 50, MAX_ITEMS = 500, MAX_BILLS = 50; static final long MAX_SKEW_SECONDS = 900;
  private static final Pattern FY = Pattern.compile("^[0-9]{4}(-[0-9]{2})?$");
  private final SyncRepository sync; private final DeviceRepository devices; private final BillingPackRepository packs; private final AuditLog audit; private final Clock clock; private final ObjectMapper mapper; private final TransactionTemplate tx;
  private final org.springframework.context.ApplicationEventPublisher events;
  DefaultSyncService(SyncRepository sync, DeviceRepository devices, BillingPackRepository packs, AuditLog audit, org.springframework.context.ApplicationEventPublisher events, Clock clock, ObjectMapper mapper, PlatformTransactionManager tm) {
    this.sync = sync; this.devices = devices; this.packs = packs; this.audit = audit; this.events = events; this.clock = clock; this.mapper = mapper; this.tx = new TransactionTemplate(tm);
  }

  /** The reason a command cannot be applied. The payload is still kept, for the owner to retry. */
  private static final class Rejected extends RuntimeException { final String code; Rejected(String code) { super(code, null, false, false); this.code = code; } }
  private record Ctx(UUID tenant, UUID user, Ref device) {}

  private Ref authenticate(UUID tenant, String key) {
    if (key == null || key.isBlank() || key.length() > 100) throw new ApiException(HttpStatus.FORBIDDEN, "DEVICE_NOT_PAIRED", "This terminal is not paired. Pair it in Settings with a code from the owner.");
    var d = devices.byKeyHash(DefaultDeviceService.hash(key)).filter(x -> x.tenantId().equals(tenant))
        .orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "DEVICE_NOT_PAIRED", "This terminal is not paired. Pair it in Settings with a code from the owner."));
    if ("REVOKED".equals(d.status())) throw new ApiException(HttpStatus.FORBIDDEN, "DEVICE_REVOKED", "This terminal was switched off by the owner.");
    return d;
  }

  @Override public PushOut push(UUID tenant, UUID user, String deviceKey, PushIn in) {
    var device = authenticate(tenant, deviceKey);
    if (!devices.offlineEnabled(tenant, device.outletId()).orElse(false)) throw ApiException.conflict("OFFLINE_DISABLED", "Offline billing is switched off for this outlet");
    if (in.commands().size() > MAX_BATCH) throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "SYNC_BATCH_TOO_LARGE", "Send at most " + MAX_BATCH + " commands at a time");
    var ctx = new Ctx(tenant, user, device);
    var results = new ArrayList<CommandResult>();
    for (var c : in.commands().stream().sorted(Comparator.comparingLong(CommandIn::deviceSeq)).toList()) results.add(one(ctx, c));
    return new PushOut(results, clock.instant());
  }

  private CommandResult one(Ctx x, CommandIn cmd) {
    var json = cmd.payload().toString(); var hash = DefaultDeviceService.hash(json);
    var prior = sync.command(x.tenant(), cmd.commandId());
    if (prior.isPresent()) {
      var p = prior.get();
      if (!p.payloadHash().equals(hash)) return rejected(cmd, "COMMAND_ID_REUSED");
      if ("REJECTED".equals(p.status())) return rejected(cmd, p.errorCode());
      return fromStored(cmd, p);
    }
    try {
      if (!ORDER_SYNC.equals(cmd.type())) throw new Rejected("UNSUPPORTED_COMMAND_TYPE");
      if (cmd.schemaVersion() != 1) throw new Rejected("UNSUPPORTED_SCHEMA_VERSION");
      return tx.execute(s -> apply(x, cmd, json, hash, null));
    } catch (Rejected r) {
      return keep(x, cmd, json, hash, r.code);
    } catch (DuplicateKeyException e) {
      var again = sync.command(x.tenant(), cmd.commandId());   // two sends of the same command at the same moment: the other one won
      if (again.isPresent() && again.get().payloadHash().equals(hash)) return fromStored(cmd, again.get());
      var why = String.valueOf(e.getMostSpecificCause().getMessage());
      LOG.warn("sync command {} could not be stored: {}", cmd.commandId(), why);
      return keep(x, cmd, json, hash, why.contains("device_seq") ? "SEQUENCE_REUSED" : why.contains("bill_number") || why.contains("bill_seq") ? "BILL_NUMBER_DUPLICATE" : why.contains("ux_orders_device_no") || why.contains("ux_kots_device_no") ? "DEVICE_NUMBER_DUPLICATE" : "APPLY_FAILED");
    } catch (RuntimeException e) {
      LOG.error("sync command {} could not be applied", cmd.commandId(), e);
      return keep(x, cmd, json, hash, "APPLY_FAILED");
    }
  }
  private static final String ORDER_SYNC = SyncDtos.ORDER_SYNC;
  private static CommandResult rejected(CommandIn c, String code) { return new CommandResult(c.commandId(), "REJECTED", code, null, List.of()); }
  /** Stores the rejected command (payload kept) in a transaction of its own, since the failed attempt was rolled back. */
  private CommandResult keep(Ctx x, CommandIn cmd, String json, String hash, String code) {
    try { tx.executeWithoutResult(s -> sync.rejectStored(x.tenant(), x.device().outletId(), x.device().id(), cmd, hash, json, code)); }
    catch (RuntimeException e) { LOG.error("rejected sync command {} could not be stored", cmd.commandId(), e); }
    return rejected(cmd, code);
  }
  private CommandResult fromStored(CommandIn cmd, SyncRepository.StoredCommand p) {
    Integer no = null; List<String> conflicts = List.of();
    try {
      if (p.resultJson() != null) { JsonNode n = mapper.readTree(p.resultJson()); if (n.hasNonNull("serverOrderNo")) no = n.get("serverOrderNo").asInt(); var cs = new ArrayList<String>(); n.path("conflicts").forEach(c -> cs.add(c.asText())); conflicts = cs; }
    } catch (JsonProcessingException e) { /* an older or odd result: the status is what matters */ }
    return new CommandResult(cmd.commandId(), "DUPLICATE", null, no, conflicts);
  }

  private OrderDoc parse(JsonNode payload) {
    OrderDoc d;
    try { d = mapper.treeToValue(payload, OrderDoc.class); } catch (JsonProcessingException | IllegalArgumentException e) { throw new Rejected("PAYLOAD_INVALID"); }
    if (d == null || d.id() == null || d.orderType() == null || d.businessDate() == null || d.createdAt() == null || d.deviceOrderNo() < 1) throw new Rejected("PAYLOAD_INVALID");
    return d;
  }

  /** Applies one order document. {@code existing} is the stored row when the owner retries a rejected command. */
  private CommandResult apply(Ctx x, CommandIn cmd, String json, String hash, UUID existing) {
    var t = x.tenant(); var dev = x.device(); var doc = parse(cmd.payload());
    if (!doc.id().equals(cmd.aggregateId())) throw new Rejected("AGGREGATE_MISMATCH");
    sync.lockAggregate(doc.id());
    UUID rowId = existing != null ? existing : sync.insertCommand(t, dev.outletId(), dev.id(), cmd, hash, json, "RECEIVED", null);
    var items = doc.items() == null ? List.<ItemDoc>of() : doc.items(); var kots = doc.kots() == null ? List.<KotDoc>of() : doc.kots(); var bills = doc.bills() == null ? List.<BillDoc>of() : doc.bills();
    validate(x, doc, items, kots, bills);
    subscriptionCheck(t, doc, bills);

    var conflicts = new ArrayList<String>();
    var serverNo = sync.serverOrderNo(t, doc.id());
    boolean isNew = serverNo.isEmpty();
    if (isNew && sync.orderTenant(doc.id()).isPresent()) throw new Rejected("ID_CONFLICT");
    int orderNo = isNew ? sync.insertOrder(t, dev.outletId(), dev.id(), x.user(), doc) : serverNo.get();
    if (isNew) {
      long skew = Math.abs(java.time.Duration.between(clock.instant(), cmd.clientCreatedAt() == null ? clock.instant() : cmd.clientCreatedAt()).getSeconds());
      if (skew > MAX_SKEW_SECONDS) { sync.insertConflict(t, dev.outletId(), dev.id(), cmd.commandId(), doc.id(), null, "CLOCK_SKEW", "WARN", json("skewSeconds", skew)); conflicts.add("CLOCK_SKEW"); }
    }
    if (isNew && doc.tableId() != null) sync.otherActiveOrderOnTable(t, doc.tableId(), doc.id()).ifPresent(other -> {
      boolean thisIsLater = doc.createdAt().isAfter(other.clientCreatedAt());
      var flagged = thisIsLater ? doc.id() : other.id();
      sync.flagAttention(t, flagged, "Two orders on one table from different counters. Merge them or leave them.");
      sync.insertConflict(t, dev.outletId(), dev.id(), cmd == null ? null : cmd.commandId(), flagged, null, "TABLE_CONFLICT", "WARN", json("order", doc.id().toString(), "otherOrder", other.id().toString()));
      conflicts.add("TABLE_CONFLICT");
    });

    Set<UUID> haveItems = sync.itemIds(t, doc.id());
    for (var i : items) {
      if (haveItems.contains(i.id())) continue;
      var now = sync.menuNow(t, dev.outletId(), i.menuItemId(), i.variantId()).orElseThrow(() -> new Rejected("MENU_ITEM_UNKNOWN"));
      sync.insertItem(t, doc.id(), i);
      if (!now.active()) { sync.insertConflict(t, dev.outletId(), dev.id(), cmd.commandId(), doc.id(), null, "ITEM_INACTIVE", "INFO", json("item", i.name())); conflicts.add("ITEM_INACTIVE"); }
      var base = i.variantId() != null && now.variantPrice() != null ? now.variantPrice() : now.basePrice();
      var extra = i.modifiers() == null ? BigDecimal.ZERO : i.modifiers().stream().map(m -> m.price() == null ? BigDecimal.ZERO : m.price()).reduce(BigDecimal.ZERO, BigDecimal::add);
      if (base.add(extra).compareTo(i.unitPrice()) != 0) { sync.insertConflict(t, dev.outletId(), dev.id(), cmd.commandId(), doc.id(), null, "PRICE_CHANGED", "INFO", json("item", i.name(), "counterPrice", i.unitPrice().toPlainString(), "menuPrice", base.add(extra).toPlainString())); conflicts.add("PRICE_CHANGED"); }
    }
    Set<UUID> haveKots = sync.kotIds(t, doc.id());
    for (var k : kots) if (!haveKots.contains(k.id())) sync.insertKot(t, dev.outletId(), dev.id(), x.user(), doc.id(), doc.businessDate(), k);
    for (var i : items) if (i.kotId() != null) sync.assignKot(t, i.id(), i.kotId());

    Set<UUID> haveBills = sync.billIds(t, doc.id()); var byItem = new HashMap<UUID, ItemDoc>(); items.forEach(i -> byItem.put(i.id(), i));
    var lastAt = doc.createdAt();
    for (var b : bills) {
      boolean newBill = !haveBills.contains(b.id());
      if (newBill) {
        sync.insertBill(t, dev.outletId(), dev.id(), doc.id(), sync.userInTenant(t, b.userId()) ? b.userId() : x.user(), b);
        switch (sync.registerSeq(t, dev.outletId(), dev.id(), b.id(), b.series(), b.fiscalYear(), b.seq())) {
          case GAP_OPENED -> { sync.insertConflict(t, dev.outletId(), dev.id(), cmd.commandId(), doc.id(), b.id(), "NUMBER_GAP", "WARN", json("seq", b.seq(), "note", "Earlier numbers of this counter have not arrived yet")); conflicts.add("NUMBER_GAP"); }
          case IN_EXPLAINED_GAP -> { sync.insertConflict(t, dev.outletId(), dev.id(), cmd.commandId(), doc.id(), b.id(), "NUMBER_GAP", "WARN", json("seq", b.seq(), "note", "This number arrived inside a gap that was already explained")); conflicts.add("NUMBER_GAP"); }
          default -> { }
        }
        var who = sync.userStatus(t, b.userId());
        if (who.isPresent() && !"ACTIVE".equals(who.get())) { sync.insertConflict(t, dev.outletId(), dev.id(), cmd.commandId(), doc.id(), b.id(), "USER_DEACTIVATED", "WARN", json("note", "The cashier's account was switched off before this bill reached Galla")); conflicts.add("USER_DEACTIVATED"); }
        if (sync.dayClosed(t, dev.outletId(), doc.businessDate())) { sync.insertConflict(t, dev.outletId(), dev.id(), cmd.commandId(), doc.id(), b.id(), "LATE_FOR_CLOSED_DAY", "WARN", json("businessDate", doc.businessDate().toString())); conflicts.add("LATE_FOR_CLOSED_DAY"); }
        var why = calcMismatch(t, dev.outletId(), b, byItem);
        if (why.isPresent()) { sync.insertConflict(t, dev.outletId(), dev.id(), cmd.commandId(), doc.id(), b.id(), "CALC_MISMATCH", "CRITICAL", why.get()); conflicts.add("CALC_MISMATCH"); }
      }
      var havePay = newBill ? Set.<UUID>of() : sync.paymentIds(t, b.id()); boolean added = false;
      if (b.payments() != null) for (var p : b.payments()) if (!havePay.contains(p.id())) { sync.insertPayment(t, dev.outletId(), dev.id(), b.id(), x.user(), p); added = true; if (p.createdAt().isAfter(lastAt)) lastAt = p.createdAt(); }
      if (newBill || added) { var tot = sync.settleBill(t, b.id(), lastAt); if (tot != null && tot.paid().compareTo(tot.grandTotal()) >= 0) events.publishEvent(new app.galla.common.BillEvents.BillPaid(t, b.id(), "OFFLINE_SYNC")); }
      if (b.generatedAt() != null && b.generatedAt().isAfter(lastAt)) lastAt = b.generatedAt();
    }
    sync.recomputeOrderStatus(t, doc.id(), lastAt);

    var status = conflicts.isEmpty() ? "APPLIED" : "CONFLICT_FLAGGED"; var distinct = conflicts.stream().distinct().toList();
    sync.finishCommand(rowId, status, json("serverOrderNo", orderNo, "conflicts", distinct), null, clock.instant());
    audit.record(AuditEvent.tenantUser(t, x.user(), "OFFLINE_ORDER_SYNCED", "order", doc.id(), Map.of("terminal", dev.name(), "deviceOrderNo", doc.deviceOrderNo(), "bills", bills.size(), "conflicts", distinct.size())));
    return new CommandResult(cmd.commandId(), status, null, orderNo, distinct);
  }

  /** Protocol checks only. Anything wrong here is a bug or tampering, never a business rule: a bill the counter completed is not refused for a price or a table. */
  private void validate(Ctx x, OrderDoc doc, List<ItemDoc> items, List<KotDoc> kots, List<BillDoc> bills) {
    var dev = x.device();
    if (!Set.of("DINE_IN", "TAKEAWAY", "DELIVERY").contains(doc.orderType())) throw new Rejected("ORDER_TYPE_INVALID");
    if ("DINE_IN".equals(doc.orderType()) && doc.tableId() == null) throw new Rejected("TABLE_REQUIRED");
    if (doc.tableId() != null && !sync.tableInOutlet(x.tenant(), dev.outletId(), doc.tableId())) throw new Rejected("TABLE_UNKNOWN");
    if (items.size() > MAX_ITEMS || bills.size() > MAX_BILLS) throw new Rejected("PAYLOAD_TOO_LARGE");
    var itemIds = new java.util.HashSet<UUID>(); var kotIds = new java.util.HashSet<UUID>();
    for (var k : kots) { if (k.id() == null || k.deviceKotNo() < 1) throw new Rejected("PAYLOAD_INVALID"); kotIds.add(k.id()); }
    for (var i : items) {
      if (i.id() == null || i.menuItemId() == null || i.quantity() == null || i.unitPrice() == null || i.name() == null || i.quantity().signum() <= 0 || i.unitPrice().signum() < 0 || !itemIds.add(i.id())) throw new Rejected("PAYLOAD_INVALID");
      if (i.kotId() != null && !kotIds.contains(i.kotId())) throw new Rejected("PAYLOAD_INVALID");
      if (i.createdAt() == null) throw new Rejected("PAYLOAD_INVALID");
    }
    for (var b : bills) {
      if (b.id() == null || b.series() == null || b.fiscalYear() == null || b.billNumber() == null || b.generatedAt() == null || b.grandTotal() == null || b.subtotal() == null || b.taxTotal() == null
          || b.totalBeforeRoundOff() == null || b.roundOff() == null || b.discountTotal() == null || b.serviceChargeTotal() == null || b.grandTotal().signum() < 0) throw new Rejected("PAYLOAD_INVALID");
      if (!dev.seriesCode().equals(b.series())) throw new Rejected("SERIES_MISMATCH");
      if (!FY.matcher(b.fiscalYear()).matches() || b.seq() < 1 || !b.billNumber().equals(String.format("%s-%s-%06d", b.series(), b.fiscalYear(), b.seq())) || b.billNumber().length() > 16) throw new Rejected("BILL_NUMBER_MALFORMED");
      if (b.discountType() != null && !Set.of("PERCENT", "AMOUNT").contains(b.discountType())) throw new Rejected("PAYLOAD_INVALID");
      if (b.lines() != null) for (var l : b.lines()) {
        if (l.type() == null || !Set.of("ITEM", "SERVICE_CHARGE").contains(l.type()) || l.quantity() == null || l.unitPrice() == null || l.gross() == null || l.discount() == null || l.taxable() == null || l.tax() == null || l.total() == null || l.name() == null) throw new Rejected("PAYLOAD_INVALID");
        if (l.orderItemId() != null && !itemIds.contains(l.orderItemId())) throw new Rejected("PAYLOAD_INVALID");
      }
      if (b.payments() != null) for (var p : b.payments()) {
        if (p.id() == null || p.amount() == null || p.amount().signum() <= 0 || p.createdAt() == null) throw new Rejected("PAYLOAD_INVALID");
        if (!Set.of("CASH", "CARD", "OTHER", "UPI").contains(p.method())) throw new Rejected("PAYMENT_METHOD_INVALID");
        if ("UPI".equals(p.method()) && (p.paymentAccountId() == null || !sync.paymentAccountExists(x.tenant(), x.device().outletId(), p.paymentAccountId()))) throw new Rejected("PAYMENT_ACCOUNT_INVALID");
        if (!"UPI".equals(p.method()) && p.paymentAccountId() != null) throw new Rejected("PAYLOAD_INVALID");
        if (!sync.shiftCoversPayment(x.tenant(), x.device().outletId(), x.user(), p.createdAt())) throw new Rejected("SHIFT_REQUIRED");
      }
    }
  }

  /** A sale made after the subscription ended is not taken in; the payload is kept so the owner can retry it once the subscription is active again. */
  private void subscriptionCheck(UUID t, OrderDoc doc, List<BillDoc> bills) {
    var until = packs.subscription(t).map(s -> SubscriptionTimes.endsAccess(s, clock.instant())).orElse(null);
    if (until == null) return;
    var latest = doc.createdAt();
    for (var b : bills) if (b.generatedAt() != null && b.generatedAt().isAfter(latest)) latest = b.generatedAt();
    if (!latest.isBefore(until)) throw new Rejected("SUBSCRIPTION_INACTIVE");
  }

  /** Works the bill out again here (plan 24.5). A difference is a CRITICAL conflict; the bill stays as the guest got it. */
  private Optional<String> calcMismatch(UUID t, UUID outlet, BillDoc b, Map<UUID, ItemDoc> items) {
    try {
      var s = packs.settings(t, outlet).orElseThrow();
      var lines = new ArrayList<Line>(); int idx = 0;
      if (b.lines() != null) for (var l : b.lines()) {
        if (!"ITEM".equals(l.type())) continue;
        var item = items.get(l.orderItemId());
        List<TaxComponent> comps = item == null || item.taxProfileId() == null ? List.of() : parts(t, item.taxProfileId());
        lines.add(new Line(String.format("%05d", idx++), l.orderItemId(), l.name(), l.quantity(), l.unitPrice(), comps));
      }
      var discount = b.discountType() == null || b.discountValue() == null ? null : new Discount(DiscountKind.valueOf(b.discountType()), b.discountValue());
      List<TaxComponent> sc = s.serviceTaxProfileId() == null ? List.of() : parts(t, s.serviceTaxProfileId());
      var options = new Options(b.pricesIncludeTax(), "NONE".equals(s.roundOffMode()) ? RoundOff.NONE : RoundOff.NEAREST_1, discount, s.serviceChargePercent(), sc, BigDecimal.ZERO, List.of(), List.of());
      var r = BillCalculator.calculate(lines, options);
      if (r.grandTotal().compareTo(b.grandTotal()) == 0 && r.taxTotal().compareTo(b.taxTotal()) == 0) return Optional.empty();
      return Optional.of(json("counterGrandTotal", b.grandTotal().toPlainString(), "serverGrandTotal", r.grandTotal().toPlainString(), "counterTax", b.taxTotal().toPlainString(), "serverTax", r.taxTotal().toPlainString()));
    } catch (RuntimeException e) {
      return Optional.of(json("reason", "The bill could not be checked: " + e.getClass().getSimpleName()));
    }
  }
  private List<TaxComponent> parts(UUID t, UUID profile) { return packs.profileParts(t, profile).stream().map((TaxPart p) -> new TaxComponent(p.name(), p.ratePercent())).toList(); }

  private String json(Object... kv) {
    var m = new java.util.LinkedHashMap<String, Object>();
    for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
    try { return mapper.writeValueAsString(m); } catch (JsonProcessingException e) { throw new IllegalStateException(e); }
  }

  @Override public List<ConflictView> conflicts(UUID t, UUID outlet, String status) {
    if (packs.settings(t, outlet).isEmpty()) throw ApiException.notFound("Outlet");
    return sync.conflicts(t, outlet, status == null || status.isBlank() ? null : status);
  }
  @Override public void resolveConflict(UUID t, UUID user, UUID id, String note) {
    if (!sync.resolveConflict(t, id, user, note, clock.instant())) {
      if (!sync.conflictExists(t, id)) throw ApiException.notFound("Conflict");
      throw ApiException.conflict("CONFLICT_ALREADY_RESOLVED", "This has already been marked as handled");
    }
    audit.record(AuditEvent.tenantUser(t, user, "SYNC_CONFLICT_RESOLVED", "sync_conflict", id, Map.of("note", note.trim())));
  }
  @Override public List<CommandView> commands(UUID t, UUID outlet, String status) {
    if (packs.settings(t, outlet).isEmpty()) throw ApiException.notFound("Outlet");
    return sync.commands(t, outlet, status == null || status.isBlank() ? null : status);
  }
  @Override public CommandResult retry(UUID t, UUID user, UUID id) {
    var row = sync.commandById(t, id).orElseThrow(() -> ApiException.notFound("Command"));
    if (!"REJECTED".equals(row.status())) throw ApiException.conflict("COMMAND_NOT_REJECTED", "Only a rejected command can be tried again");
    var dev = devices.byId(t, row.deviceId()).orElseThrow(() -> ApiException.notFound("Terminal"));
    if ("REVOKED".equals(dev.status())) throw ApiException.conflict("DEVICE_REVOKED", "This terminal was switched off");
    var payload = sync.payloadOf(t, id).orElseThrow(() -> ApiException.notFound("Command"));
    JsonNode node; try { node = mapper.readTree(payload); } catch (JsonProcessingException e) { throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PAYLOAD_INVALID", "The stored payload cannot be read"); }
    var order = parse(node);
    var cmd = new CommandIn(row.commandId(), row.deviceSeq(), ORDER_SYNC, 1, order.id(), null, clock.instant(), node);
    var ctx = new Ctx(t, user, dev);
    try {
      var res = tx.execute(s -> {
        var r = apply(ctx, cmd, payload, row.payloadHash(), row.id());
        return new CommandResult(row.id(), r.result(), null, r.serverOrderNo(), r.conflicts());
      });
      audit.record(AuditEvent.tenantUser(t, user, "SYNC_COMMAND_RETRIED", "sync_command", id, Map.of("result", res.result())));
      return res;
    } catch (Rejected r) {
      tx.executeWithoutResult(s -> sync.rejectStored(t, dev.outletId(), dev.id(), cmd, row.payloadHash(), payload, r.code));
      throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, r.code, "The command is still rejected: " + r.code);
    }
  }

  @Override public List<GapView> gaps(UUID t, UUID outlet, String status) {
    if (packs.settings(t, outlet).isEmpty()) throw ApiException.notFound("Outlet");
    return sync.gaps(t, outlet, status == null || status.isBlank() ? null : status);
  }
  @Override public void explainGap(UUID t, UUID user, UUID id, String explanation) {
    if (!sync.explainGap(t, id, user, explanation, clock.instant())) {
      if (!sync.gapExists(t, id)) throw ApiException.notFound("Gap");
      throw ApiException.conflict("GAP_NOT_OPEN", "This gap was already filled or explained");
    }
    audit.record(AuditEvent.tenantUser(t, user, "BILL_GAP_EXPLAINED", "bill_number_gap", id, Map.of("explanation", explanation.trim())));
  }

  /** Owner: takes in the unsent-orders file of a terminal that was switched off. Only what was made before it was switched off, and only within 7 days. */
  @Override public PushOut finalSync(UUID t, UUID user, UUID deviceId, FinalIn in) {
    var dev = devices.byId(t, deviceId).orElseThrow(() -> ApiException.notFound("Terminal"));
    if (!"REVOKED".equals(dev.status())) throw ApiException.conflict("DEVICE_NOT_REVOKED", "This terminal is still switched on. It sends its own orders.");
    var revokedAt = devices.revokedAt(t, deviceId).orElseThrow();
    if (clock.instant().isAfter(revokedAt.plus(FINAL_SYNC_WINDOW))) throw ApiException.conflict("FINAL_SYNC_WINDOW_PASSED", "Orders from a switched-off terminal can be taken in for 7 days after it was switched off");
    var ctx = new Ctx(t, user, dev); var results = new ArrayList<CommandResult>();
    for (var node : in.orders()) {
      var order = node == null ? null : tryParse(node);
      var id = UUID.nameUUIDFromBytes((deviceId + ":" + DefaultDeviceService.hash(String.valueOf(node))).getBytes(java.nio.charset.StandardCharsets.UTF_8));
      if (order == null) { results.add(new CommandResult(id, "REJECTED", "PAYLOAD_INVALID", null, List.of())); continue; }
      if (createdAfter(order, revokedAt)) { results.add(new CommandResult(id, "REJECTED", "CREATED_AFTER_SWITCH_OFF", null, List.of())); continue; }
      var cmd = new CommandIn(id, sync.nextDeviceSeq(deviceId), ORDER_SYNC, 1, order.id(), null, clock.instant(), node);
      results.add(one(ctx, cmd));
    }
    audit.record(AuditEvent.tenantUser(t, user, "FINAL_SYNC", "device", deviceId, Map.of("orders", in.orders().size())));
    return new PushOut(results, clock.instant());
  }
  static final java.time.Duration FINAL_SYNC_WINDOW = java.time.Duration.ofDays(7);
  private OrderDoc tryParse(JsonNode n) { try { return parse(n); } catch (Rejected r) { return null; } }
  private static boolean createdAfter(OrderDoc d, java.time.Instant at) {
    if (d.createdAt().isAfter(at)) return true;
    if (d.bills() != null) for (var b : d.bills()) {
      if (b.generatedAt() != null && b.generatedAt().isAfter(at)) return true;
      if (b.payments() != null) for (var p : b.payments()) if (p.createdAt() != null && p.createdAt().isAfter(at)) return true;
    }
    return false;
  }
}
