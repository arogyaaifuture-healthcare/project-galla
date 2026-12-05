package app.galla.setup;
import app.galla.setup.SetupDtos.*;
import java.util.List;
import java.util.UUID;
public interface SetupService {
  List<TaxProfileView> taxProfiles(UUID tenant);
  TaxProfileView createTaxProfile(UUID tenant, UUID user, TaxProfileIn in);
  TaxProfileView updateTaxProfile(UUID tenant, UUID user, UUID id, TaxProfilePatch patch);
  BillingSettings billingSettings(UUID tenant, UUID outlet);
  BillingSettings saveBillingSettings(UUID tenant, UUID user, String role, UUID outlet, BillingSettings in);
  List<StationView> stations(UUID tenant, UUID outlet);
  StationView createStation(UUID tenant, UUID user, StationIn in);
  StationView updateStation(UUID tenant, UUID user, UUID id, StationPatch patch);
  List<AreaView> areas(UUID tenant, UUID outlet);
  AreaView createArea(UUID tenant, UUID user, AreaIn in);
  AreaView updateArea(UUID tenant, UUID user, UUID id, AreaPatch patch);
  List<TableView> tables(UUID tenant, UUID outlet);
  TableView createTable(UUID tenant, UUID user, TableIn in);
  TableView updateTable(UUID tenant, UUID user, UUID id, TablePatch patch);
}
