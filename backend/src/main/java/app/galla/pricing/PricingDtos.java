package app.galla.pricing;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.UUID;

public final class PricingDtos {
  private PricingDtos() {}
  private static final String MONEY = "^\\d{1,10}(\\.\\d{1,2})?$";
  private static final String PCT = "^(100(\\.0{1,2})?|\\d{1,2}(\\.\\d{1,2})?)$";
  private static final String TIME = "^([01]\\d|2[0-3]):[0-5]\\d$";
  private static final String DATE = "^\\d{4}-\\d{2}-\\d{2}$";
  private static final String TYPE = "DINE_IN|TAKEAWAY|DELIVERY";

  /** Create and replace use the same body; the outlet comes from the request. */
  public record RuleBody(@NotBlank @Size(max = 80) String name, @NotNull @Pattern(regexp = "ITEM|VARIANT|CATEGORY") String scopeType,
      UUID menuItemId, UUID variantId, UUID categoryId,
      @NotEmpty @Size(max = 7) List<@NotNull @Min(1) @Max(7) Integer> weekdays,
      @NotNull @Pattern(regexp = TIME, message = "Use a time like 17:00") String startTime, @NotNull @Pattern(regexp = TIME, message = "Use a time like 19:00") String endTime,
      @Pattern(regexp = DATE, message = "Use a date like 2026-12-31") String validFrom, @Pattern(regexp = DATE, message = "Use a date like 2026-12-31") String validTo,
      @NotEmpty @Size(max = 3) List<@NotNull @Pattern(regexp = TYPE) String> orderTypes,
      @NotNull @Pattern(regexp = "PRICE_OVERRIDE|PERCENT_OFF|PERCENT_MORE") String action,
      @Pattern(regexp = MONEY, message = "Enter the price like 99 or 99.50") String price,
      @Pattern(regexp = PCT, message = "Percent off must be between 0 and 100") String percentOff,
      @Pattern(regexp = PCT, message = "Percent extra must be between 0 and 100") String percentMore,
      @Min(0) @Max(1000) Integer priority, Boolean active,
      @Size(max = 200) List<@NotNull UUID> tableIds, @Size(max = 50) List<@NotNull UUID> areaIds) {}

  public record RuleView(UUID id, String name, String scopeType, UUID menuItemId, UUID variantId, UUID categoryId, String targetName,
      List<Integer> weekdays, String startTime, String endTime, String validFrom, String validTo, List<String> orderTypes,
      String action, String price, String percentOff, String percentMore, int priority, boolean active, boolean activeNow,
      List<UUID> tableIds, List<UUID> areaIds, List<Overlap> overlaps) {}

  /** Another switched-on rule that can match the same order lines at the same time. {@code winner} is THIS (the rule it is listed on), OTHER, or LOWER_PRICE (decided by the lower price). */
  public record Overlap(String name, String scopeType, String winner) {}

  /** What the order screen needs: who a rule covers and whether it is running right now. The server still decides the real price when a line is added. */
  public record PosPriceRule(UUID id, String name, String scopeType, UUID menuItemId, UUID variantId, UUID categoryId, List<String> orderTypes,
      String action, String price, String percentOff, String percentMore, List<UUID> tableIds, List<UUID> areaIds, boolean activeNow) {}

  /** The answer to "what would this item cost then?". {@code ruleId} and {@code ruleName} are empty when the usual menu price applies. */
  public record PriceCheck(String itemName, String listPrice, String price, UUID ruleId, String ruleName) {}
}
