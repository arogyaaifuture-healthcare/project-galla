package app.galla.outlet;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.UUID;
public final class OutletSettings {
  private OutletSettings() {}
  public record View(UUID id, String code, String name, String addressLine1, String addressLine2, String city, String state, String postalCode, String phone, String email,
      String gstin, String fssai, String billHeader, String billFooter, boolean eodEmailEnabled, String eodEmailTime, List<String> eodEmailRecipients,
      String legalName, String stateCode, String pan, String registrationType, String documentTitle, boolean printHsn, String placeOfSupplyMode, String billLanguage, long version) {}
  /** Every field optional: only what is sent changes. A blank string clears an optional field. */
  public record Patch(@Size(min = 1, max = 120) String name, @Size(max = 120) String addressLine1, @Size(max = 120) String addressLine2, @Size(max = 60) String city, @Size(max = 60) String state,
      @Pattern(regexp = "^$|^[0-9]{6}$", message = "PIN code must be 6 digits") String postalCode,
      @Pattern(regexp = "^$|^\\+?[0-9]{8,15}$", message = "Enter a valid phone number") String phone, @Pattern(regexp = "^$|^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$", message = "Enter a valid email") String email,
      @Pattern(regexp = "^$|^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$", message = "GSTIN must be 15 characters like 27ABCDE1234F1Z5") String gstin,
      @Pattern(regexp = "^$|^[0-9]{14}$", message = "FSSAI number must be 14 digits") String fssai,
      @Size(max = 200) String billHeader, @Size(max = 200) String billFooter,
      Boolean eodEmailEnabled, @Pattern(regexp = "^$|^([01][0-9]|2[0-3]):[0-5][0-9]$", message = "Time must look like 23:30") String eodEmailTime,
      @Size(max = 5, message = "At most 5 email addresses") List<@Pattern(regexp = "^[^@\\s,]+@[^@\\s,]+\\.[^@\\s,]+$", message = "Enter valid email addresses") @Size(max = 120) String> eodEmailRecipients, @Size(max = 150) String legalName,
      @Pattern(regexp = "^$|^[0-9]{2}$", message = "State code must be 2 digits like 27") String stateCode,
      @Pattern(regexp = "^$|^[A-Z]{5}[0-9]{4}[A-Z]$", message = "PAN must look like ABCDE1234F") String pan,
      @Pattern(regexp = "^(REGULAR|COMPOSITION|UNREGISTERED)$", message = "Choose a registration type") String registrationType,
      @Pattern(regexp = "^(TAX_INVOICE|BILL_OF_SUPPLY|INVOICE|BILL)$", message = "Choose a document title") String documentTitle,
      Boolean printHsn,
      @Pattern(regexp = "^(OUTLET_STATE|DESTINATION_STATE)$", message = "Choose a place of supply mode") String placeOfSupplyMode,
      @Pattern(regexp = "^(en|hi)$", message = "Choose a bill language") String billLanguage,
      @NotNull Long version) {}
  /** A new outlet: only the name is needed; country, currency and tax basics are copied from the first outlet. */
  public record NewOutlet(@NotBlank @Size(max = 120) String name, @Size(max = 60) String city,
      @Pattern(regexp = "^$|^\\+?[0-9]{8,15}$", message = "Enter a valid phone number") String phone) {}
}
