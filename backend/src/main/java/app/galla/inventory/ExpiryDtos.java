package app.galla.inventory;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Request and response shapes for stock expiry dates. */
final class ExpiryDtos {
  private ExpiryDtos() {}
  record LotIn(@NotNull UUID outletId, @NotNull UUID stockItemId, @NotNull @DecimalMin(value = "0.0001") BigDecimal quantity, @NotNull LocalDate expiresOn, @Size(max = 200) String note) {}
  record CloseIn(@NotNull String outcome) {}
  /** {@code status} is EXPIRED, TODAY, SOON (within 3 days) or OK. */
  record Lot(UUID id, UUID stockItemId, String itemName, String unit, BigDecimal quantity, LocalDate expiresOn, int daysLeft, String status, String note) {}
  record ExpiryView(List<Lot> lots, int expired, int soon) {}
}
