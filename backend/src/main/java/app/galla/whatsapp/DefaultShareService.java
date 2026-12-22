package app.galla.whatsapp;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.billing.BillingDtos.BillView;
import app.galla.billing.BillingService;
import app.galla.common.ApiException;
import app.galla.whatsapp.WhatsappDtos.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultShareService implements ShareService {
  private static final Pattern TOKEN = Pattern.compile("^[A-Za-z0-9_-]{16,64}$");
  private static final SecureRandom RANDOM = new SecureRandom();
  private final ShareRepository repo; private final BillingService bills; private final AuditLog audit; private final Clock clock;
  DefaultShareService(ShareRepository repo, BillingService bills, AuditLog audit, Clock clock) { this.repo = repo; this.bills = bills; this.audit = audit; this.clock = clock; }

  static String hash(String token) {
    try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8))); }
    catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
  }
  private static ApiException invalidPhone() { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_PHONE_NUMBER", "That mobile number does not look right. Check it, or type it with the country code, like +91 98765 43210."); }
  private static ApiException expired() { return new ApiException(HttpStatus.GONE, "BILL_LINK_EXPIRED", "This bill link has expired. Please ask the restaurant."); }

  private PhoneNumbers.Result phone(String raw, String country, boolean allowLandline) {
    var p = PhoneNumbers.normalize(raw, country);
    if (!p.valid()) throw invalidPhone();
    if (p.landline() && !allowLandline) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "NOT_A_MOBILE_NUMBER", "This looks like a landline, not a mobile. WhatsApp needs a mobile number. Send anyway only if you are sure.");
    return p;
  }

  @Override @Transactional
  public ShareOut createLink(UUID tenant, UUID user, UUID billId, ShareIn in) {
    BillView bill = bills.get(tenant, billId);
    if ("VOID".equals(bill.status())) throw ApiException.conflict("BILL_VOID", "This bill was voided, so it cannot be shared.");
    var outlet = repo.outletOfBill(tenant, billId).orElseThrow(() -> ApiException.notFound("Bill"));
    String e164 = null, consent = null;
    if (in.phone() != null && !in.phone().isBlank()) {
      e164 = phone(in.phone(), outlet.countryCode(), in.allowLandline()).e164();
      var newest = repo.newestConsent(tenant, e164, "BILL");
      if (in.consentConfirmed()) {
        if (in.statementShown() == null || in.statementShown().isBlank()) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "The consent sentence shown to the customer is needed.");
        if (newest.isEmpty() || !"OPTED_IN".equals(newest.get())) {
          repo.insertConsent(tenant, outlet.id(), e164, "BILL", "OPTED_IN", "IN_PERSON", in.statementShown().trim(), user);
          audit.record(AuditEvent.tenantUser(tenant, user, "WHATSAPP_CONSENT_RECORDED", "customer_consent", billId, Map.of("status", "OPTED_IN", "phone", PhoneNumbers.mask(e164))));
        }
        consent = "OPTED_IN";
      } else if (newest.isPresent() && "OPTED_IN".equals(newest.get())) consent = "OPTED_IN";
      else throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "WHATSAPP_CONSENT_REQUIRED", newest.isPresent() ? "This customer asked not to get bills on WhatsApp. Ask them in person first." : "Tick the box to confirm the customer agrees to get the bill on WhatsApp.");
    }
    byte[] raw = new byte[16]; RANDOM.nextBytes(raw);
    String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    var expires = clock.instant().plus(Duration.ofDays(outlet.shareDays()));
    repo.insertLink(tenant, billId, hash(token), expires, user);
    audit.record(AuditEvent.tenantUser(tenant, user, "BILL_SHARE_LINK_CREATED", "bill", billId, Map.of("withPhone", e164 != null)));
    return new ShareOut(token, expires, e164, PhoneNumbers.mask(e164), consent);
  }

  @Override @Transactional
  public void revokeLinks(UUID tenant, UUID user, UUID billId) {
    bills.get(tenant, billId);
    int n = repo.revokeLinks(tenant, billId, clock.instant());
    audit.record(AuditEvent.tenantUser(tenant, user, "BILL_SHARE_LINKS_REVOKED", "bill", billId, Map.of("count", n)));
  }

  @Override @Transactional(readOnly = true)
  public BillTarget target(String token) {
    if (token == null || !TOKEN.matcher(token).matches()) throw expired();
    var link = repo.findLink(hash(token)).orElseThrow(DefaultShareService::expired);
    if (link.revokedAt() != null || !clock.instant().isBefore(link.expiresAt())) throw expired();
    var o = repo.outletOfBill(link.tenantId(), link.billId()).orElseThrow(DefaultShareService::expired);
    return new BillTarget(link.tenantId(), o.id(), link.billId(), bills.get(link.tenantId(), link.billId()).status());
  }

  @Override @Transactional
  public PublicBill publicBill(String token) {
    if (token == null || !TOKEN.matcher(token).matches()) throw expired();
    var link = repo.findLink(hash(token)).orElseThrow(DefaultShareService::expired);
    var now = clock.instant();
    if (link.revokedAt() != null || !now.isBefore(link.expiresAt())) throw expired();
    repo.touchLink(link.id(), now);
    BillView b = bills.get(link.tenantId(), link.billId());
    var o = repo.outletOfBill(link.tenantId(), link.billId()).orElseThrow(DefaultShareService::expired);
    List<String> addr = new ArrayList<>();
    if (b.header() != null && b.header().legalName() != null && !b.header().legalName().equals(o.name())) addr.add(b.header().legalName());
    for (var l : new String[] { o.addressLine1(), o.addressLine2(), joinNonBlank(", ", o.city(), o.state(), o.postalCode()) }) if (l != null && !l.isBlank()) addr.add(l);
    var outlet = new PublicOutlet(o.name(), addr, o.phone(), o.taxLabel(), b.header() != null && b.header().gstin() != null ? b.header().gstin() : o.taxNo(), o.licenseLabel(), o.licenseNo(), o.currencySymbol());
    var lines = b.lines().stream().map(l -> new PublicLine(l.name(), l.quantity(), l.unitPrice(), l.total())).toList();
    var taxes = b.taxSummary().stream().map(t -> new PublicTax(t.name(), t.ratePercent(), t.amount())).toList();
    var paidWith = b.payments().stream().filter(p -> "SUCCESS".equals(p.status())).map(p -> p.method()).distinct().toList();
    return new PublicBill(outlet, b.billNumber(), b.status(), b.generatedAt(), b.pricesIncludeTax(), b.subtotal(), b.discountTotal(), b.serviceChargeTotal(), taxes, b.roundOff(), b.grandTotal(), b.amountPaid(),
        "PAID".equals(b.status()), lines, paidWith, b.couponCode(), b.complimentary(), b.tipTotal());
  }
  private static String joinNonBlank(String sep, String... parts) {
    var sb = new StringBuilder(); for (var p : parts) if (p != null && !p.isBlank()) { if (sb.length() > 0) sb.append(sep); sb.append(p.trim()); } return sb.toString();
  }

  @Override
  public ConsentView consent(UUID tenant, UUID outlet, String phone) {
    var o = repo.outlet(tenant, outlet).orElseThrow(() -> ApiException.notFound("Outlet"));
    String e164 = phone(phone, o.countryCode(), true).e164();
    return new ConsentView(PhoneNumbers.mask(e164), repo.newestConsent(tenant, e164, "BILL").orElse("NONE"), null);
  }

  @Override @Transactional
  public ConsentView recordConsent(UUID tenant, UUID user, UUID outletId, ConsentIn in) {
    var o = repo.outlet(tenant, outletId).orElseThrow(() -> ApiException.notFound("Outlet"));
    String e164 = phone(in.phone(), o.countryCode(), true).e164();
    var now = clock.instant();
    repo.insertConsent(tenant, outletId, e164, "BILL", in.status(), "STAFF_RECORDED", in.statementShown().trim(), user);
    audit.record(AuditEvent.tenantUser(tenant, user, "WHATSAPP_CONSENT_RECORDED", "customer_consent", outletId, Map.of("status", in.status(), "phone", PhoneNumbers.mask(e164))));
    return new ConsentView(PhoneNumbers.mask(e164), in.status(), now);
  }
}
