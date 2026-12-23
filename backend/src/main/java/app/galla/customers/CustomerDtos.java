package app.galla.customers;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Customers, their account (credit) ledger, loyalty points and reservations. */
public final class CustomerDtos {
  private CustomerDtos() {}
  public record CustomerIn(@NotBlank @Size(max = 120) String name, @NotBlank @Size(max = 20) String phone, @Email @Size(max = 160) String email, @Size(max = 300) String notes,
      @Size(max = 150) String legalName, @Pattern(regexp = "^$|^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$", message = "GSTIN looks wrong") String gstin,
      @DecimalMin("0") @DecimalMax("10000000") @Digits(integer = 8, fraction = 2) BigDecimal creditLimit) {}
  /** A saved customer who has not been back for a while: the last paid visit, how many visits, and what they spent. */
  public record LapsedRow(UUID id, String name, String phone, java.time.LocalDate lastVisit, int visits, BigDecimal spend) {}
  public record CustomerRow(UUID id, String name, String phone, BigDecimal balance, int points) {}
  public record CustomerView(UUID id, String name, String phone, String email, String notes, String legalName, String gstin, BigDecimal creditLimit, BigDecimal balance, BigDecimal creditAvailable, int points, int visits, BigDecimal spend, Instant lastVisit) {}
  public record LedgerEntry(UUID id, String type, BigDecimal amount, String billNumber, String method, String reference, String reason, LocalDate businessDate, Instant createdAt) {}
  public record PointsEntry(UUID id, String type, int points, String billNumber, String reason, Instant expiresAt, Instant createdAt) {}
  public record CustomerDetail(CustomerView customer, List<LedgerEntry> ledger, List<PointsEntry> points) {}
  public record SettleIn(@NotNull UUID outletId, @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 10, fraction = 2) BigDecimal amount, @NotNull @Pattern(regexp = "CASH|CARD|UPI|OTHER") String method, @Size(max = 60) String reference) {}
  public record LedgerAdjustIn(@NotNull UUID outletId, @NotNull @Digits(integer = 10, fraction = 2) BigDecimal amount, @NotBlank @Size(min = 5, max = 200) String reason) {}
  public record PointsAdjustIn(@NotNull @Min(-1000000) @Max(1000000) Integer points, @NotBlank @Size(max = 200) String reason) {}
  public record LoyaltyIn(boolean enabled, @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 8, fraction = 2) BigDecimal spendPerPoint, @NotNull @Pattern(regexp = "GRAND_TOTAL|TAXABLE_VALUE") String earnOn,
      @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 6, fraction = 2) BigDecimal rupeesPerPoint, @NotNull @Min(0) @Max(1000000) Integer minRedeemPoints,
      @NotNull @DecimalMin("1") @DecimalMax("100") @Digits(integer = 3, fraction = 2) BigDecimal maxRedeemPercent, @Min(30) @Max(3650) Integer expiryDays) {}
  public record LoyaltyView(boolean enabled, BigDecimal spendPerPoint, String earnOn, BigDecimal rupeesPerPoint, int minRedeemPoints, BigDecimal maxRedeemPercent, Integer expiryDays) {}
  public record OrderCustomerIn(UUID customerId) {}

  public record ReservationIn(@NotNull UUID outletId, @NotBlank @Size(max = 120) String guestName, @Pattern(regexp = "^$|^\\+?[0-9]{7,15}$", message = "Phone number looks wrong") String guestPhone,
      @NotNull @Min(1) @Max(100) Integer partySize, UUID tableId, UUID customerId, @NotNull Instant reservedFor, @Min(15) @Max(480) Integer durationMinutes, @Size(max = 300) String notes,
      @Pattern(regexp = "STAFF|PHONE|WALK_IN_WAITLIST") String source) {}
  public record ReservationView(UUID id, UUID outletId, String guestName, String guestPhone, int partySize, UUID tableId, String tableName, UUID customerId, Instant reservedFor, Instant reservedUntil, int durationMinutes, String status, String source, String notes, Instant seatedAt, String cancelReason) {}
  public record CustomerReasonIn(@NotBlank @Size(max = 200) String reason) {}
  public record TokenRow(UUID orderId, String label, String state, Instant since) {}
}
