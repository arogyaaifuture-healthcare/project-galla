package app.galla.integration;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultWebhookService implements WebhookService {
  private final OrderInboxRepository repo; private final OrderInboxService inbox; private final AdapterRegistry adapters; private final IntegrationSecretBox box; private final AuditLog audit; private final Clock clock;
  DefaultWebhookService(OrderInboxRepository repo, OrderInboxService inbox, AdapterRegistry adapters, IntegrationSecretBox box, AuditLog audit, Clock clock) {
    this.repo = repo; this.inbox = inbox; this.adapters = adapters; this.box = box; this.audit = audit; this.clock = clock;
  }
  private static ApiException invalidSignature() { return new ApiException(HttpStatus.UNAUTHORIZED, "WEBHOOK_SIGNATURE_INVALID", "The signature does not match"); }

  @Override @Transactional public String handle(String provider, UUID accountId, String rawBody, Map<String, String> headers) {
    // An unknown, switched-off or wrong-provider address all look the same from outside: not found.
    var account = repo.account(accountId).filter(a -> a.provider().equals(provider) && !"DISABLED".equals(a.status())).orElseThrow(() -> ApiException.notFound("Webhook address"));
    var adapter = adapters.find(provider).orElseThrow(() -> ApiException.notFound("Webhook address"));
    // No secret on file means nothing can be verified, so nothing is accepted.
    var stored = repo.webhookSecret(accountId).orElseThrow(DefaultWebhookService::invalidSignature);
    WebhookEvent event;
    try { event = adapter.parse(rawBody, headers, box.decrypt(stored)); }
    catch (WebhookRejectedException e) {
      if (e.badSignature()) throw invalidSignature();
      throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "WEBHOOK_PAYLOAD_INVALID", e.getMessage());
    }
    repo.markSeen(accountId, clock.instant());
    if (event.kind() == WebhookEvent.Kind.NEW_ORDER) {
      var r = inbox.receive(accountId, event.order());
      if (r.created()) {
        var data = new LinkedHashMap<String, Object>(); data.put("provider", provider); data.put("externalOrderId", event.externalOrderId()); data.put("status", r.status());
        audit.record(AuditEvent.system(account.tenantId(), "ONLINE_ORDER_RECEIVED", "external_order", r.id(), data));
      }
      return r.created() ? "RECEIVED" : "DUPLICATE";
    }
    return inbox.applyProviderStatus(accountId, event.externalOrderId(), event.status(), event.providerEventId(), event.reason()).name();
  }

}
