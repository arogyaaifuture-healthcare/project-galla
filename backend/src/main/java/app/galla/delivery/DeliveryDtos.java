package app.galla.delivery;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class DeliveryDtos {
  private DeliveryDtos() {}
  private static final String MONEY = "^\\d{1,8}(\\.\\d{1,2})?$", KM = "^\\d{1,4}(\\.\\d{1,2})?$";

  public record DeliverySettingsIn(@NotNull @Pattern(regexp = "NONE|FLAT|DISTANCE_SLABS") String mode, @Pattern(regexp = MONEY) String flatCharge, @Pattern(regexp = MONEY) String freeAbove,
      @Pattern(regexp = KM) String maxRadiusKm, @NotNull @Pattern(regexp = "^[123](\\.\\d{1,2})?$") String distanceFactor, UUID taxProfileId,
      @DecimalMin("-90") @DecimalMax("90") BigDecimal latitude, @DecimalMin("-180") @DecimalMax("180") BigDecimal longitude) {}
  public record DeliverySettingsView(String mode, String flatCharge, String freeAbove, String maxRadiusKm, String distanceFactor, UUID taxProfileId, BigDecimal latitude, BigDecimal longitude, int arrivingRadiusM, int avgSpeedKmph) {}
  public record DeliverySlabIn(@NotNull @Pattern(regexp = KM) String fromKm, @NotNull @Pattern(regexp = KM) String toKm, @NotNull @Pattern(regexp = MONEY) String charge) {}
  public record DeliverySlabsIn(@NotNull @Size(max = 30) List<@Valid DeliverySlabIn> slabs) {}
  public record DeliverySlabView(String fromKm, String toKm, String charge) {}
  public record DeliveryQuoteIn(UUID outletId, @NotNull @DecimalMin("-90") @DecimalMax("90") BigDecimal destLat, @NotNull @DecimalMin("-180") @DecimalMax("180") BigDecimal destLng, @Pattern(regexp = MONEY) String subtotalAfterDiscount) {}
  public record DeliveryQuoteOut(String distanceKm, String charge, String reason) {}

  public record RiderIn(@NotNull UUID outletId, @NotBlank @Size(max = 80) String name, @NotBlank @Size(max = 20) String phone, @Size(max = 60) String vehicle,
      @NotNull @Pattern(regexp = "OWN|PARTNER") String riderType, @Size(max = 80) String partnerName, UUID userId, Boolean active, @Pattern(regexp = "AVAILABLE|OFFLINE") String status) {}
  public record RiderView(UUID id, UUID outletId, String name, String phone, String vehicle, String riderType, String partnerName, UUID userId, boolean active, String status) {}

  public record DeliveryIn(@NotBlank @Size(max = 120) String customerName, @NotBlank @Size(max = 20) String customerPhone, @NotBlank @Size(max = 300) String addressText,
      @DecimalMin("-90") @DecimalMax("90") BigDecimal destLat, @DecimalMin("-180") @DecimalMax("180") BigDecimal destLng) {}
  public record DeliveryEvent(String status, Instant at, String note) {}
  public record DeliveryView(UUID id, UUID orderId, int orderNo, String status, String customerName, String customerPhone, String addressText, BigDecimal destLat, BigDecimal destLng,
      String distanceKm, String chargeOverride, UUID riderId, String riderName, String riderType, Integer etaMinutes, String trackingToken, boolean partnerOrder, String partnerName, String externalRef,
      Instant createdAt, List<DeliveryEvent> timeline) {}
  public record DeliveryStatusIn(@NotNull @Pattern(regexp = "PREPARING|READY|PICKED_UP|DELIVERED|CANCELLED|FAILED") String to, @Size(max = 200) String note) {}
  public record DeliveryAssignIn(@NotNull UUID riderId) {}
  public record DeliveryOverrideIn(@Pattern(regexp = MONEY) String charge, @NotBlank @Size(min = 5, max = 200) String reason) {}

  public record RiderPoint(@NotNull @DecimalMin("-90") @DecimalMax("90") BigDecimal latitude, @NotNull @DecimalMin("-180") @DecimalMax("180") BigDecimal longitude,
      @DecimalMin("0") BigDecimal accuracyM, @DecimalMin("0") BigDecimal speedMps, @DecimalMin("0") @DecimalMax("360") BigDecimal headingDeg, @NotNull Instant recordedAt) {}
  public record RiderLocationIn(@NotNull UUID deliveryId, @NotNull @Size(min = 1, max = 10) List<@Valid RiderPoint> points) {}
  public record RiderLocationOut(int saved, int dropped) {}
  public record RiderJobView(UUID id, int orderNo, String status, String customerName, String customerPhone, String addressText, BigDecimal destLat, BigDecimal destLng, String cashToCollect, String distanceKm) {}

  /** Where staff see the rider: the newest saved point (null when none yet) and the rider's name. */
  public record RiderPlace(TrackPoint location, String riderName, boolean riderHasLogin) {}
  public record TrackPoint(BigDecimal latitude, BigDecimal longitude, Instant at) {}
  public record TrackView(String status, List<DeliveryEvent> timeline, String outletName, String outletPhone, String riderFirstName, BigDecimal destLat, BigDecimal destLng, TrackPoint riderLocation, Integer etaMinutes, boolean arriving) {}

  // ---- rider offers and the rider's own page
  public record RiderOfferSettings(boolean enabled, int seconds) {}
  public record RiderOfferSettingsIn(@NotNull Boolean enabled, @NotNull @Min(15) @Max(300) Integer seconds) {}
  /** A delivery offered to this rider: they accept or decline before secondsLeft runs out. The customer's phone is kept back until they accept. */
  public record RiderOfferView(UUID deliveryId, int orderNo, String customerName, String addressText, String distanceKm, String cashToCollect, Instant expiresAt, int secondsLeft) {}
  /** For the staff board: which rider a ready delivery is waiting on. */
  public record OpenOfferView(UUID deliveryId, UUID riderId, String riderName, Instant expiresAt) {}
  public record OfferAnswerOut(boolean ok) {}
  public record RiderSummary(String name, String status, int deliveredToday, int failedToday, int activeNow, int deliveredTotal, String avgMinutesToday, String rating, int ratingCount) {}
}
