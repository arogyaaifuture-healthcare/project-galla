package app.galla.ownsite;

import app.galla.guestorder.GuestOrderDtos.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class OwnSiteDtos {
  private OwnSiteDtos() {}
  static final String MONEY = "^\\d{1,8}(\\.\\d{1,2})?$", HHMM = "^([01]\\d|2[0-3]):[0-5]\\d$";

  /** The owner's settings. slug may be left out to keep the current one (or get a suggested one the first time). */
  public record OwnPageIn(@Pattern(regexp = "^[a-z0-9][a-z0-9-]{1,38}[a-z0-9]$", message = "Use 3 to 40 lowercase letters, numbers or dashes") String slug, @NotNull Boolean enabled, @NotNull Boolean acceptsTakeaway, @NotNull Boolean acceptsDelivery,
                       @NotNull @Pattern(regexp = MONEY) String minOrder, @NotNull @Min(5) @Max(240) Integer prepMinutes, @Pattern(regexp = HHMM) String openFrom, @Pattern(regexp = HHMM) String openTo, @NotNull Boolean paused,
                       @Size(max = 200) String message, Boolean autoAccept) {}
  public record OwnPageView(String slug, boolean enabled, boolean acceptsTakeaway, boolean acceptsDelivery, String minOrder, int prepMinutes, String openFrom, String openTo, boolean paused, String message, boolean autoAccept) {}

  /** What the guest's page shows. open=false carries a reason in closedReason; the menu is still shown so people can look. */
  public record OwnPublicPage(String restaurant, String outlet, boolean open, String closedReason, boolean takeaway, boolean delivery, String minOrder, int prepMinutes, String message,
                           List<PubCategory> categories, List<PubItem> items, List<PubGroup> groups) {}
  public record OwnOrderIn(@NotNull @Pattern(regexp = "TAKEAWAY|DELIVERY") String type, @NotBlank @Size(max = 60) String name, @NotBlank @Size(max = 20) String phone, @Size(max = 300) String address,
                        @NotEmpty @Size(max = 20) List<@Valid LineIn> lines, @Size(max = 200) String note, @Size(max = 64) String key, @Size(max = 100) String website) {}
  /** stage (only once accepted): ACCEPTED, PREPARING, READY, ON_THE_WAY or DONE; null while waiting or turned down. */
  public record OwnOrderView(UUID id, String status, String message, int prepMinutes, String stage) {}
  public record OwnPending(UUID id, String type, String name, String phone, String address, String note, String estimate, Instant createdAt, List<GuestLine> lines) {}
  public record OwnRejectIn(@NotBlank @Size(min = 3, max = 200) String reason) {}
}
