package app.galla.guestorder;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class GuestOrderDtos {
  private GuestOrderDtos() {}
  static final String QTY = "^\\d{1,2}$";

  public record LineIn(@NotNull UUID menuItemId, UUID variantId, @Size(max = 30) List<UUID> modifierIds, @NotBlank @Pattern(regexp = QTY, message = "Quantity must be a whole number up to 99") String quantity, @Size(max = 200) String notes) {}
  public record GuestIn(@NotEmpty @Size(max = 20) List<@Valid LineIn> lines, @Size(max = 60) String guestName, @Size(max = 200) String note) {}
  public record ModeIn(@NotNull @Pattern(regexp = "OFF|APPROVE|AUTO") String mode) {}
  public record ModeView(String mode) {}
  public record TableQr(UUID tableId, String tableName, String token) {}

  /** What the guest's page shows: only what can be ordered now. Prices are menu prices; the bill is the final amount. */
  public record PubModifier(UUID id, String name, String price) {}
  public record PubGroup(UUID id, String name, int minSelect, int maxSelect, List<PubModifier> modifiers) {}
  public record PubVariant(UUID id, String name, String price) {}
  public record PubItem(UUID id, UUID categoryId, String name, String price, String foodType, List<PubVariant> variants, List<UUID> groupIds, String photo, String description) {}
  public record PubCategory(UUID id, String name) {}
  public record PublicMenu(String restaurant, String outlet, String table, String mode, List<PubCategory> categories, List<PubItem> items, List<PubGroup> groups) {}
  /** SENT = in the kitchen already; WAITING = the staff must accept it first. */
  public record GuestOrderView(UUID id, String status, String message) {}

  public record GuestLine(String name, String variant, String quantity, String notes) {}
  public record PendingView(UUID id, UUID tableId, String tableName, String guestName, String note, Instant createdAt, List<GuestLine> lines) {}
  public record RejectIn(@NotBlank @Size(min = 3, max = 200) String reason) {}
}
