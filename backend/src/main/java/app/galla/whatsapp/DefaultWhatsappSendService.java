package app.galla.whatsapp;

import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.billing.BillingService;
import app.galla.common.ApiException;
import app.galla.whatsapp.WhatsappDtos.ShareIn;
import app.galla.whatsapp.WhatsappMessageRepository.Row;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultWhatsappSendService implements WhatsappSendService {
  static final int MAX_ATTEMPTS = 5;
  private static final Logger log = LoggerFactory.getLogger(DefaultWhatsappSendService.class);
  private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
  private final WhatsappMessageRepository repo; private final WhatsappSettings cfg; private final WhatsappSender sender; private final ShareService shares; private final BillingService bills;
  private final AuditLog audit; private final Clock clock; private final ObjectMapper om; private final String publicUrl;
  DefaultWhatsappSendService(WhatsappMessageRepository repo, WhatsappSettings cfg, WhatsappSender sender, ShareService shares, BillingService bills, AuditLog audit, Clock clock, ObjectMapper om, @Value("${galla.public-url}") String publicUrl) {
    this.repo = repo; this.cfg = cfg; this.sender = sender; this.shares = shares; this.bills = bills; this.audit = audit; this.clock = clock; this.om = om; this.publicUrl = publicUrl.endsWith("/") ? publicUrl.substring(0, publicUrl.length() - 1) : publicUrl;
  }

  @Override @Transactional
  public Queued queue(UUID tenant, UUID user, UUID billId, ShareIn in) {
    if (!cfg.ready()) throw ApiException.conflict("WHATSAPP_NOT_ENABLED", "Automatic WhatsApp is not switched on for this restaurant yet. Use Share on WhatsApp for now.");
    var outletId = repo.outletOfBill(tenant, billId).orElseThrow(() -> ApiException.notFound("Bill"));
    if (!repo.autoSend(tenant, outletId)) throw ApiException.conflict("WHATSAPP_AUTO_OFF", "Automatic WhatsApp is off for this outlet. An owner or manager can switch it on in Setup.");
    if (in.phone() == null || in.phone().isBlank()) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PHONE_REQUIRED", "Enter the guest's mobile number.");
    var bill = bills.get(tenant, billId);
    if ("VOID".equals(bill.status())) throw ApiException.conflict("BILL_VOID", "This bill was voided, so it cannot be sent.");
    var link = shares.createLink(tenant, user, billId, in);          // checks the number and the guest's consent exactly as the manual share does
    var o = repo.outletFacts(tenant, outletId).orElseThrow(() -> ApiException.notFound("Outlet"));
    var name = in.customerName() != null && !in.customerName().isBlank() ? in.customerName().trim() : bill.customerName() != null && !bill.customerName().isBlank() ? bill.customerName().trim() : "guest";
    var when = bill.generatedAt() == null ? "" : WHEN.format(bill.generatedAt().atZone(ZoneId.of(o.timezone())));
    var amount = o.currencySymbol() + " " + bill.grandTotal();
    var params = List.of(name, o.name(), amount, when, publicUrl + "/b/" + link.token(), o.name());
    var id = repo.enqueue(tenant, outletId, billId, link.phoneE164(), params, user).orElseThrow(() -> ApiException.conflict("ALREADY_QUEUED", "This bill was already sent to this number."));
    audit.record(AuditEvent.tenantUser(tenant, user, "WHATSAPP_QUEUED", "bill", billId, Map.of("phone", link.phoneMasked())));
    return new Queued(id, "QUEUED", link.phoneMasked());
  }

  @Override public List<Row> forBill(UUID tenant, UUID bill) { bills.get(tenant, bill); return repo.forBill(tenant, bill); }

  @Override public Availability availability(UUID tenant, UUID outlet) {
    return new Availability(cfg.ready(), repo.autoSend(tenant, outlet));
  }
  @Override @Transactional
  public Availability setAutoSend(UUID tenant, UUID user, UUID outlet, boolean on) {
    if (on && !cfg.ready()) throw ApiException.conflict("WHATSAPP_NOT_ENABLED", "The server is not connected to WhatsApp yet, so this cannot be switched on. See docs/WHATSAPP_META_SETUP.md.");
    if (!repo.setAutoSend(tenant, outlet, on)) throw ApiException.notFound("Outlet");
    audit.record(AuditEvent.tenantUser(tenant, user, "WHATSAPP_AUTO_SEND_CHANGED", "outlet", outlet, Map.of("enabled", on)));
    return availability(tenant, outlet);
  }

  @Override public int dispatchDue() {
    if (!cfg.ready()) return 0;
    int sent = 0;
    for (var m : repo.claimDue(20)) {
      var r = sender.send(m.phone(), cfg.template(), cfg.lang(), m.params());
      if (r.ok()) { repo.markSent(m.id(), r.messageId(), clock.instant()); sent++; }
      else if (r.retry() && m.attempts() < MAX_ATTEMPTS) repo.markRetry(m.id(), r.error(), clock.instant().plus(Duration.ofMinutes(Math.min(60, 1L << m.attempts()))));
      else { repo.markFailed(m.id(), r.error()); log.warn("WhatsApp message {} failed: {}", m.id(), r.error()); }
    }
    return sent;
  }

  @Override public boolean webhook(String raw, String signature) {
    if (cfg.appSecret().isEmpty() || raw == null || signature == null || !signature.startsWith("sha256=")) return false;
    try {
      var mac = Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(cfg.appSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      var expected = HexFormat.of().formatHex(mac.doFinal(raw.getBytes(StandardCharsets.UTF_8)));
      if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), signature.substring(7).toLowerCase().getBytes(StandardCharsets.UTF_8))) return false;
    } catch (java.security.GeneralSecurityException e) { return false; }
    try {
      for (var entry : om.readTree(raw).path("entry")) for (var ch : entry.path("changes")) for (var st : ch.path("value").path("statuses")) {
        var id = st.path("id").asText(""); if (id.isEmpty()) continue;
        var status = switch (st.path("status").asText("")) { case "sent" -> "SENT"; case "delivered" -> "DELIVERED"; case "read" -> "READ"; case "failed" -> "FAILED"; default -> ""; };
        if (!status.isEmpty()) repo.applyStatus(id, status, st.path("errors").path(0).path("title").asText(null));
      }
    } catch (java.io.IOException e) { log.warn("WhatsApp webhook body could not be read", e); }
    return true;
  }

  @Override public String verify(String mode, String token, String challenge) {
    var expected = cfg.verifyToken();
    if (!"subscribe".equals(mode) || expected.isEmpty() || token == null || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8))) return null;
    return challenge == null ? "" : challenge;
  }
}
