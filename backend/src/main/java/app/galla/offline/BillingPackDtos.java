package app.galla.offline;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class BillingPackDtos {
  private BillingPackDtos() {}
  public record TaxPart(String name, BigDecimal ratePercent) {}
  /** The tax parts of one menu item; an item with no tax is absent from the list. */
  public record ItemTax(UUID menuItemId, List<TaxPart> parts) {}
  /**
   * Everything a terminal needs, besides the menu itself, to work out a bill with no internet: the same settings the server's bill
   * calculator reads, and the tax of every item. Refreshed whenever the terminal is online.
   */
  public record BillingPack(UUID outletId, String timezone, int dayStartHour, int fiscalYearStartMonth, boolean pricesIncludeTax, String roundOffMode, BigDecimal serviceChargePercent,
      List<TaxPart> serviceChargeTax, BigDecimal cashierDiscountLimitPercent, boolean shiftsRequired, int offlineMaxHours, List<ItemTax> itemTaxes, Instant fetchedAt) {}
}
