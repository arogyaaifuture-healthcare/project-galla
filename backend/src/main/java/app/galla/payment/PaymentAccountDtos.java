package app.galla.payment;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/** The restaurant's own UPI accounts (plan 21). Only the owner sees the UPI ID and payee name; managers and cashiers just pick a label. */
public final class PaymentAccountDtos {
  private PaymentAccountDtos() {}
  public static final String VPA = "^[A-Za-z0-9._-]{2,256}@[A-Za-z][A-Za-z0-9]{1,63}$";
  public record View(UUID id, UUID outletId, String label, String vpa, String payeeName, String qrMode, boolean isDefault, boolean active) {}
  public record In(@NotNull UUID outletId, @NotBlank @Size(max = 40) String label, @NotBlank @Pattern(regexp = VPA, message = "Enter a UPI ID like shop@bank") String vpa,
      @NotBlank @Size(max = 99) String payeeName, Boolean makeDefault) {}
  public record Patch(@Size(min = 1, max = 40) String label, @Pattern(regexp = VPA, message = "Enter a UPI ID like shop@bank") String vpa, @Size(min = 1, max = 99) String payeeName, Boolean active) {}
}
