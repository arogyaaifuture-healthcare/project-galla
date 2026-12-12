package app.galla.coupons;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class CouponDtos {
  private CouponDtos() {}
  private static final String MONEY = "^\\d{1,10}(\\.\\d{1,2})?$";

  /** Everything the owner sets on a coupon. {@code outletId} null = every outlet. Percent coupons take 0-100; the cap only makes sense for percent coupons. */
  public record CouponIn(@NotBlank @Pattern(regexp = "^[A-Za-z0-9_-]{3,24}$", message = "Code must be 3 to 24 letters, digits, - or _") String code, UUID outletId, @Size(max = 200) String description,
      @NotNull @Pattern(regexp = "PERCENT|AMOUNT") String discountType, @NotBlank @Pattern(regexp = MONEY, message = "Value must be a number with at most 2 decimals") String value,
      @Pattern(regexp = MONEY, message = "Maximum discount must have at most 2 decimals") String maxDiscount, @Pattern(regexp = MONEY, message = "Minimum bill must have at most 2 decimals") String minBill,
      Instant validFrom, Instant validTo, @Size(min = 1, max = 7) List<@Min(1) @Max(7) Integer> weekdays, @Size(min = 1, max = 3) List<@Pattern(regexp = "DINE_IN|TAKEAWAY|DELIVERY") String> orderTypes,
      @Min(1) @Max(100000000) Integer usageLimitTotal, @Min(1) @Max(100000000) Integer usageLimitPerCustomer, @Min(1) @Max(100000000) Integer usageLimitPerDay) {}

  public record ActiveIn(@NotNull Boolean active) {}

  public record CouponView(UUID id, UUID outletId, String code, String description, String discountType, String value, String maxDiscount, String minBill, Instant validFrom, Instant validTo,
      List<Integer> weekdays, List<String> orderTypes, Integer usageLimitTotal, Integer usageLimitPerCustomer, Integer usageLimitPerDay, boolean active, int used, Instant createdAt) {}
}
