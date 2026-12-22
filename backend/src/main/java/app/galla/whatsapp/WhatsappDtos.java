package app.galla.whatsapp;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class WhatsappDtos {
  private WhatsappDtos() {}
  /** Making a link for a bill. With a phone, the customer's consent is needed: ticked now (`consentConfirmed`, with the exact sentence shown) or recorded earlier. */
  public record ShareIn(@Size(max = 30) String phone, @Size(max = 80) String customerName, boolean consentConfirmed, @Size(max = 300) String statementShown, boolean allowLandline) {}
  /** `token` goes into the address /b/{token}; it is shown once and never stored in readable form. */
  public record ShareOut(String token, Instant expiresAt, String phoneE164, String phoneMasked, String consent) {}
  public record ConsentIn(@NotBlank @Size(max = 30) String phone, @NotBlank @Pattern(regexp = "OPTED_IN|OPTED_OUT") String status, @NotBlank @Size(max = 300) String statementShown, boolean allowLandline) {}
  public record ConsentView(String phoneMasked, String status, Instant recordedAt) {}

  public record PublicOutlet(String name, List<String> addressLines, String phone, String taxLabel, String taxNo, String licenseLabel, String licenseNo, String currencySymbol) {}
  public record PublicLine(String name, String quantity, String unitPrice, String total) {}
  public record PublicTax(String name, String ratePercent, String amount) {}
  /** What the customer's phone may see. Never the customer's phone number, staff names, notes or anything of other bills. */
  public record PublicBill(PublicOutlet outlet, String billNumber, String status, Instant generatedAt, boolean pricesIncludeTax, String subtotal, String discountTotal, String serviceChargeTotal,
      List<PublicTax> taxes, String roundOff, String grandTotal, String amountPaid, boolean paid, List<PublicLine> lines, List<String> paidWith, String couponCode, boolean complimentary, String tipTotal) {}
  public record LinkInfo(UUID id, UUID tenantId, UUID billId, Instant expiresAt, Instant revokedAt) {}
  public record OutletFacts(UUID id, String name, String countryCode, int shareDays, String addressLine1, String addressLine2, String city, String state, String postalCode, String phone,
      String taxLabel, String taxNo, String licenseLabel, String licenseNo, String currencySymbol) {}
  /** Which bill a valid public link points to; used by pages that hang off the bill link (customer feedback). */
  public record BillTarget(UUID tenantId, UUID outletId, UUID billId, String billStatus) {}
}
