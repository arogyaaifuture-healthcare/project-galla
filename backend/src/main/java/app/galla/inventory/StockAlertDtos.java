package app.galla.inventory;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Price-rise and low-margin alerts, and the stock variance report. */
public final class StockAlertDtos {
  private StockAlertDtos() {}

  /** An ingredient whose latest purchase price is higher than the purchase before it. Prices are per kg or litre when the stock unit is grams or millilitres, otherwise per stock unit. */
  public record PriceRise(UUID stockItemId, String name, String perUnit, BigDecimal previousPrice, BigDecimal latestPrice, BigDecimal changePercent, LocalDate boughtOn, List<String> dishes) {}
  /** A dish whose margin (price less recipe cost, as a share of price) is below the chosen minimum. */
  public record LowMarginDish(String targetType, UUID targetId, String name, BigDecimal price, BigDecimal cost, BigDecimal marginPercent) {}
  public record PriceAlertReport(int days, BigDecimal minMargin, List<PriceRise> priceRises, List<LowMarginDish> lowMargin) {}

  /**
   * What happened to one ingredient between two dates. Closing = opening + bought + transfersIn + transfersOut + used + wasted + found + other (out and used are negative).
   * "found" is what a count or adjustment added (+) or took away (-): the part nothing else explains.
   */
  public record VarianceRow(UUID stockItemId, String name, String unit, BigDecimal opening, BigDecimal bought, BigDecimal transfersIn, BigDecimal transfersOut, BigDecimal used, BigDecimal wasted,
                            BigDecimal found, BigDecimal other, BigDecimal closing, BigDecimal foundValue, BigDecimal foundPercent, boolean needsCheck) {}
  public record VarianceReport(LocalDate from, LocalDate to, BigDecimal missingValue, BigDecimal extraValue, List<VarianceRow> rows) {}
}
