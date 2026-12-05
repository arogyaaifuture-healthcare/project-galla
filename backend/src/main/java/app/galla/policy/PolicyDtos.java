package app.galla.policy;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

public final class PolicyDtos {
  private PolicyDtos() {}
  public static final String KINDS = "NC|REFUND|CASH_MOVEMENT|CREDIT_ADJUSTMENT";
  public static final String ROLES = "OWNER|MANAGER|CASHIER|CAPTAIN|KITCHEN|RIDER|INVENTORY";

  public record ReasonCodeIn(@NotNull @Pattern(regexp = KINDS) String kind,
      @NotBlank @Pattern(regexp = "^[A-Z0-9_]{2,30}$", message = "Use capital letters, digits and underscores, 2 to 30 characters") String code,
      @NotBlank @Size(max = 80) String label) {}
  public record ReasonCodePatch(@Size(min = 1, max = 80) String label, Boolean active) {}
  public record ReasonCodeView(UUID id, String kind, String code, String label, boolean active) {}

  public record PermissionIn(@NotNull @Pattern(regexp = ROLES) String role, @NotNull @Pattern(regexp = "OPEN_ITEM") String permission, @NotNull Boolean allowed) {}
  public record PermissionsIn(@NotEmpty @Size(max = 40) List<@Valid PermissionIn> permissions) {}
  /** {@code custom} is false while the outlet still uses the built-in default for this role. */
  public record PermissionView(String role, String permission, boolean allowed, boolean custom) {}
}
