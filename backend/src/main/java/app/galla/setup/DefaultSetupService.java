package app.galla.setup;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.setup.SetupDtos.*;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultSetupService implements SetupService {
  private final SetupRepository repo; private final AuditLog audit;
  DefaultSetupService(SetupRepository repo, AuditLog audit) { this.repo = repo; this.audit = audit; }

  private void requireOutlet(UUID t, UUID o) { if (!repo.outletBelongsToTenant(t, o)) throw ApiException.notFound("Outlet"); }
  private void log(UUID t, UUID user, String action, String type, UUID id, Map<String, Object> data) { audit.record(AuditEvent.tenantUser(t, user, action, type, id, data)); }
  private static ApiException dup(String code, String what) { return ApiException.conflict(code, what + " with this name already exists"); }

  private static void validateComponents(List<TaxComponentIn> comps) {
    var seen = new HashSet<String>(); var total = BigDecimal.ZERO;
    for (var c : comps) {
      if (!seen.add(c.name().trim().toLowerCase())) throw ApiException.conflict("TAX_COMPONENT_DUPLICATE", "Each tax component name must be unique inside a profile");
      total = total.add(new BigDecimal(c.ratePercent()));
    }
    if (total.compareTo(BigDecimal.valueOf(100)) > 0) throw ApiException.conflict("TAX_RATE_TOO_HIGH", "Total tax rate cannot exceed 100%");
  }

  // ---- tax profiles
  @Override public List<TaxProfileView> taxProfiles(UUID t) { return repo.taxProfiles(t); }
  @Override @Transactional public TaxProfileView createTaxProfile(UUID t, UUID user, TaxProfileIn in) {
    validateComponents(in.components());
    try {
      var id = repo.createTaxProfile(t, in.name().trim());
      repo.replaceComponents(t, id, in.components());
      log(t, user, "TAX_PROFILE_CREATED", "tax_profile", id, Map.of("name", in.name().trim()));
      return repo.taxProfile(t, id).orElseThrow();
    } catch (DuplicateKeyException e) { throw dup("TAX_PROFILE_EXISTS", "A tax profile"); }
  }
  /** Existing bills keep their own snapshot of tax lines, so editing a profile never changes history. */
  @Override @Transactional public TaxProfileView updateTaxProfile(UUID t, UUID user, UUID id, TaxProfilePatch p) {
    if (repo.taxProfile(t, id).isEmpty()) throw ApiException.notFound("Tax profile");
    if (p.components() != null) validateComponents(p.components());
    try {
      repo.updateTaxProfile(t, id, p.name() == null ? null : p.name().trim(), p.active());
      if (p.components() != null) repo.replaceComponents(t, id, p.components());
    } catch (DuplicateKeyException e) { throw dup("TAX_PROFILE_EXISTS", "A tax profile"); }
    var v = repo.taxProfile(t, id).orElseThrow();
    log(t, user, "TAX_PROFILE_UPDATED", "tax_profile", id, Map.of("name", v.name(), "active", v.active(), "totalRate", v.totalRatePercent()));
    return v;
  }

  @Override public BillingSettings billingSettings(UUID t, UUID o) { return repo.billingSettings(t, o).orElseThrow(() -> ApiException.notFound("Outlet")); }
  @Override @Transactional public BillingSettings saveBillingSettings(UUID t, UUID user, String role, UUID o, BillingSettings in) {
    requireOutlet(t, o);
    if (in.serviceChargeTaxProfileId() != null && !repo.taxProfileActive(t, in.serviceChargeTaxProfileId())) throw ApiException.notFound("Tax profile");
    var cur = repo.billingSettings(t, o).orElseThrow();
    var m = merged(in, cur);
    if (!"OWNER".equals(role) && !sameEverydaySettings(m, cur)) throw new ApiException(HttpStatus.FORBIDDEN, "OWNER_ONLY", "Only the owner can change packaging, complimentary, open item, tip, shift and credit settings");
    if (m.packagingTaxProfileId() != null && !repo.taxProfileActive(t, m.packagingTaxProfileId())) throw ApiException.notFound("Tax profile");
    if (m.packagingOrderTypes().isEmpty()) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PACKAGING_ORDER_TYPES", "Pick at least one order type for the packaging charge");
    if ("FLAT_PER_ORDER".equals(m.packagingMode()) && new BigDecimal(m.packagingFlatCharge()).signum() <= 0) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PACKAGING_CHARGE_REQUIRED", "Enter the packaging charge per order");
    if (new BigDecimal(m.openItemMaxPrice()).signum() <= 0) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "OPEN_ITEM_MAX_PRICE", "The open item price limit must be more than zero");
    repo.saveBillingSettings(t, o, m);
    var saved = repo.billingSettings(t, o).orElseThrow();
    var data = new java.util.LinkedHashMap<String, Object>();
    data.put("pricesIncludeTax", saved.pricesIncludeTax()); data.put("roundOff", saved.roundOffMode()); data.put("serviceCharge", saved.serviceChargePercent()); data.put("cashierDiscountLimit", saved.cashierDiscountLimitPercent());
    data.put("packagingMode", saved.packagingMode()); data.put("packagingFlatCharge", saved.packagingFlatCharge()); data.put("ncTaxMode", saved.ncTaxMode()); data.put("openItemsEnabled", saved.openItemsEnabled()); data.put("openItemMaxPrice", saved.openItemMaxPrice());
    data.put("tipsEnabled", saved.tipsEnabled()); data.put("shiftsRequired", saved.shiftsRequired()); data.put("creditSalesEnabled", saved.creditSalesEnabled());
    log(t, user, "BILLING_SETTINGS_CHANGED", "outlet", o, data);
    return saved;
  }
  /** A save that leaves out an everyday-billing field keeps what is stored. */
  static BillingSettings merged(BillingSettings in, BillingSettings cur) {
    return new BillingSettings(in.pricesIncludeTax(), in.roundOffMode(), in.serviceChargePercent(), in.serviceChargeTaxProfileId(), in.cashierDiscountLimitPercent(),
        or(in.packagingMode(), cur.packagingMode()), norm(or(in.packagingFlatCharge(), cur.packagingFlatCharge())), in.packagingOrderTypes() != null ? List.copyOf(new java.util.LinkedHashSet<>(in.packagingOrderTypes())) : cur.packagingOrderTypes(),
        in.packagingTaxProfileId() != null ? in.packagingTaxProfileId() : cur.packagingTaxProfileId(), or(in.ncTaxMode(), cur.ncTaxMode()), or(in.openItemsEnabled(), cur.openItemsEnabled()),
        norm(or(in.openItemMaxPrice(), cur.openItemMaxPrice())), or(in.tipsEnabled(), cur.tipsEnabled()), or(in.shiftsRequired(), cur.shiftsRequired()), or(in.creditSalesEnabled(), cur.creditSalesEnabled()));
  }
  private static <T> T or(T v, T d) { return v != null ? v : d; }
  private static String norm(String money) { return new BigDecimal(money).setScale(2, java.math.RoundingMode.UNNECESSARY).toPlainString(); }
  static boolean sameEverydaySettings(BillingSettings a, BillingSettings b) {
    return a.packagingMode().equals(b.packagingMode()) && new BigDecimal(a.packagingFlatCharge()).compareTo(new BigDecimal(b.packagingFlatCharge())) == 0 && new java.util.HashSet<>(a.packagingOrderTypes()).equals(new java.util.HashSet<>(b.packagingOrderTypes()))
        && java.util.Objects.equals(a.packagingTaxProfileId(), b.packagingTaxProfileId()) && a.ncTaxMode().equals(b.ncTaxMode()) && a.openItemsEnabled().equals(b.openItemsEnabled())
        && new BigDecimal(a.openItemMaxPrice()).compareTo(new BigDecimal(b.openItemMaxPrice())) == 0 && a.tipsEnabled().equals(b.tipsEnabled()) && a.shiftsRequired().equals(b.shiftsRequired()) && a.creditSalesEnabled().equals(b.creditSalesEnabled());
  }

  // ---- stations
  @Override public List<StationView> stations(UUID t, UUID o) { requireOutlet(t, o); return repo.stations(t, o); }
  @Override @Transactional public StationView createStation(UUID t, UUID user, StationIn in) {
    requireOutlet(t, in.outletId());
    try {
      var s = repo.createStation(t, in.outletId(), in.name().trim());
      log(t, user, "STATION_CREATED", "kitchen_station", s.id(), Map.of("name", s.name()));
      return s;
    } catch (DuplicateKeyException e) { throw dup("STATION_EXISTS", "A station"); }
  }
  @Override @Transactional public StationView updateStation(UUID t, UUID user, UUID id, StationPatch p) {
    try {
      var s = repo.updateStation(t, id, p.name() == null ? null : p.name().trim(), p.active()).orElseThrow(() -> ApiException.notFound("Station"));
      log(t, user, "STATION_UPDATED", "kitchen_station", id, Map.of("name", s.name(), "active", s.active()));
      return s;
    } catch (DuplicateKeyException e) { throw dup("STATION_EXISTS", "A station"); }
  }

  // ---- floor
  @Override public List<AreaView> areas(UUID t, UUID o) { requireOutlet(t, o); return repo.areas(t, o); }
  @Override @Transactional public AreaView createArea(UUID t, UUID user, AreaIn in) {
    requireOutlet(t, in.outletId());
    try {
      var a = repo.createArea(t, in.outletId(), in.name().trim(), in.sortOrder() == null ? 0 : in.sortOrder());
      log(t, user, "AREA_CREATED", "dining_area", a.id(), Map.of("name", a.name()));
      return a;
    } catch (DuplicateKeyException e) { throw dup("AREA_EXISTS", "An area"); }
  }
  @Override @Transactional public AreaView updateArea(UUID t, UUID user, UUID id, AreaPatch p) {
    try {
      var a = repo.updateArea(t, id, p.name() == null ? null : p.name().trim(), p.sortOrder(), p.active()).orElseThrow(() -> ApiException.notFound("Area"));
      log(t, user, "AREA_UPDATED", "dining_area", id, Map.of("name", a.name(), "active", a.active()));
      return a;
    } catch (DuplicateKeyException e) { throw dup("AREA_EXISTS", "An area"); }
  }
  @Override public List<TableView> tables(UUID t, UUID o) { requireOutlet(t, o); return repo.tables(t, o); }
  @Override @Transactional public TableView createTable(UUID t, UUID user, TableIn in) {
    requireOutlet(t, in.outletId());
    if (!repo.areaInOutlet(t, in.outletId(), in.areaId())) throw ApiException.notFound("Area");
    try {
      var v = repo.createTable(t, in.outletId(), in.areaId(), in.name().trim(), in.capacity() == null ? 4 : in.capacity(), in.sortOrder() == null ? 0 : in.sortOrder());
      log(t, user, "TABLE_CREATED", "dining_table", v.id(), Map.of("name", v.name()));
      return v;
    } catch (DuplicateKeyException e) { throw dup("TABLE_EXISTS", "A table"); }
  }
  @Override @Transactional public TableView updateTable(UUID t, UUID user, UUID id, TablePatch p) {
    var outlet = repo.tableOutlet(t, id).orElseThrow(() -> ApiException.notFound("Table"));
    if (p.areaId() != null && !repo.areaInOutlet(t, outlet, p.areaId())) throw ApiException.notFound("Area");
    if (Boolean.FALSE.equals(p.active()) && repo.tableHasOpenOrder(t, id)) throw ApiException.conflict("TABLE_IN_USE", "This table has a running order and cannot be disabled");
    try {
      var v = repo.updateTable(t, id, p.name() == null ? null : p.name().trim(), p.capacity(), p.areaId(), p.sortOrder(), p.active()).orElseThrow(() -> ApiException.notFound("Table"));
      log(t, user, "TABLE_UPDATED", "dining_table", id, Map.of("name", v.name(), "active", v.active()));
      return v;
    } catch (DuplicateKeyException e) { throw dup("TABLE_EXISTS", "A table"); }
  }
}
