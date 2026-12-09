package app.galla.offline;
import app.galla.offline.BillingPackDtos.TaxPart;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Port: the settings and taxes a terminal needs for offline billing. */
public interface BillingPackRepository {
  record OutletSettings(String timezone, int dayStartHour, int fiscalYearStartMonth, boolean pricesIncludeTax, String roundOffMode, BigDecimal serviceChargePercent, UUID serviceTaxProfileId, BigDecimal cashierDiscountLimitPercent, boolean shiftsRequired, int offlineMaxHours) {}
  Optional<OutletSettings> settings(UUID tenant, UUID outlet);
  List<TaxPart> profileParts(UUID tenant, UUID profile);
  /** Tax parts of each active menu item of the outlet that has a tax profile, in a stable order. */
  Map<UUID, List<TaxPart>> itemParts(UUID tenant, UUID outlet);
}
