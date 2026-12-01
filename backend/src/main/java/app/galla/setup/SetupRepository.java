package app.galla.setup;
import app.galla.setup.SetupDtos.*;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
/** Storage port for tax profiles, kitchen stations and the floor plan. Every method is tenant-scoped. */
public interface SetupRepository {
  boolean outletBelongsToTenant(UUID tenant, UUID outlet);
  List<TaxProfileView> taxProfiles(UUID tenant);
  Optional<TaxProfileView> taxProfile(UUID tenant, UUID id);
  UUID createTaxProfile(UUID tenant, String name);
  boolean updateTaxProfile(UUID tenant, UUID id, String name, Boolean active);
  void replaceComponents(UUID tenant, UUID profile, List<TaxComponentIn> components);
  Optional<BillingSettings> billingSettings(UUID tenant, UUID outlet);
  void saveBillingSettings(UUID tenant, UUID outlet, BillingSettings s);
  boolean taxProfileActive(UUID tenant, UUID id);
  List<StationView> stations(UUID tenant, UUID outlet);
  StationView createStation(UUID tenant, UUID outlet, String name);
  Optional<StationView> updateStation(UUID tenant, UUID id, String name, Boolean active);
  List<AreaView> areas(UUID tenant, UUID outlet);
  AreaView createArea(UUID tenant, UUID outlet, String name, int sort);
  Optional<AreaView> updateArea(UUID tenant, UUID id, String name, Integer sort, Boolean active);
  boolean areaInOutlet(UUID tenant, UUID outlet, UUID area);
  List<TableView> tables(UUID tenant, UUID outlet);
  Optional<TableView> table(UUID tenant, UUID id);
  TableView createTable(UUID tenant, UUID outlet, UUID area, String name, int capacity, int sort);
  Optional<TableView> updateTable(UUID tenant, UUID id, String name, Integer capacity, UUID area, Integer sort, Boolean active);
  Optional<UUID> tableOutlet(UUID tenant, UUID id);
  boolean tableHasOpenOrder(UUID tenant, UUID id);
}
