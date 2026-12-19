package app.galla.alerts;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public final class AlertsDtos {
  private AlertsDtos() {}
  public record Settings(boolean alertsEnabled, boolean digestEnabled, int digestHour, boolean voidEnabled, BigDecimal voidAmount, boolean discountEnabled, BigDecimal discountPercent,
                         boolean refundEnabled, BigDecimal refundAmount, boolean cashEnabled, BigDecimal cashDifference) {}
  public record SettingsIn(boolean alertsEnabled, boolean digestEnabled, @Min(0) @Max(23) int digestHour, boolean voidEnabled, @NotNull @DecimalMin("0") @DecimalMax("10000000") BigDecimal voidAmount,
                           boolean discountEnabled, @NotNull @DecimalMin("1") @DecimalMax("100") BigDecimal discountPercent, boolean refundEnabled, @NotNull @DecimalMin("0") @DecimalMax("10000000") BigDecimal refundAmount,
                           boolean cashEnabled, @NotNull @DecimalMin("0") @DecimalMax("10000000") BigDecimal cashDifference) {}
  /** The settings plus what the server can actually do today, so the screen says plainly what is missing. */
  public record SettingsView(Settings settings, boolean whatsappConnected, boolean whatsappTemplates) {}
  public record PersonView(UUID userId, String name, String role, String email, boolean emailOn, boolean whatsappOn, boolean consent, boolean hasPhone, String phoneMasked) {}
  public record RecipientsView(boolean configured, boolean whatsappConnected, boolean whatsappTemplates, List<PersonView> people) {}
  public record RecipientIn(@NotNull UUID userId, boolean emailOn, boolean whatsappOn, boolean consent) {}
  public record RecipientsIn(@NotNull @Size(max = 30) List<@Valid RecipientIn> people) {}
  public record LogRow(String kind, String summary, String at) {}
  public record TestOut(int emails, int whatsapp, String note) {}
}
