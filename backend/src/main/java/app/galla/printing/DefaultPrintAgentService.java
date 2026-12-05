package app.galla.printing;
import app.galla.audit.AuditEvent;
import app.galla.audit.AuditLog;
import app.galla.common.ApiException;
import app.galla.printing.AgentDtos.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultPrintAgentService implements PrintAgentService {
  static final int MAX_ATTEMPTS = 5, BATCH = 10;
  static final Duration ONLINE_WITHIN = Duration.ofSeconds(30), STALE_CLAIM = Duration.ofSeconds(60);
  private static final String PREFIX = "galla_agt_";
  private final PrintAgentRepository repo; private final PrintRepository printers; private final AuditLog audit; private final Clock clock; private final SecureRandom random = new SecureRandom();
  DefaultPrintAgentService(PrintAgentRepository repo, PrintRepository printers, AuditLog audit, Clock clock) { this.repo = repo; this.printers = printers; this.audit = audit; this.clock = clock; }

  static String hash(String token) {
    try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8))); }
    catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
  }
  private PrintAgentRepository.AgentRef auth(String token) {
    if (token == null || !token.startsWith(PREFIX) || token.length() > 100) throw new ApiException(HttpStatus.UNAUTHORIZED, "AGENT_TOKEN_INVALID", "This print agent is not recognised. Create it again in Settings.");
    return repo.byTokenHash(hash(token)).orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "AGENT_TOKEN_INVALID", "This print agent is not recognised or was switched off."));
  }

  @Override @Transactional public AgentCreated create(UUID t, UUID user, AgentIn in) {
    if (!printers.outletInTenant(t, in.outletId())) throw ApiException.notFound("Outlet");
    var bytes = new byte[32]; random.nextBytes(bytes);
    var token = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    var a = repo.insert(t, in.outletId(), in.name(), hash(token));
    audit.record(AuditEvent.tenantUser(t, user, "PRINT_AGENT_CREATED", "print_agent", a.id(), Map.of("name", a.name())));
    return new AgentCreated(a.id(), a.name(), token);
  }
  @Override public List<AgentView> list(UUID t, UUID outlet) {
    if (!printers.outletInTenant(t, outlet)) throw ApiException.notFound("Outlet");
    return repo.list(t, outlet, clock.instant().minus(ONLINE_WITHIN));
  }
  @Override @Transactional public AgentView setActive(UUID t, UUID user, UUID id, boolean active) {
    var a = repo.setActive(t, id, active, clock.instant().minus(ONLINE_WITHIN)).orElseThrow(() -> ApiException.notFound("Print agent"));
    audit.record(AuditEvent.tenantUser(t, user, active ? "PRINT_AGENT_ENABLED" : "PRINT_AGENT_DISABLED", "print_agent", id, Map.of("name", a.name())));
    return a;
  }
  @Override public List<JobView> jobs(UUID t, UUID outlet) {
    if (!printers.outletInTenant(t, outlet)) throw ApiException.notFound("Outlet");
    return repo.jobs(t, outlet, 50);
  }
  @Override @Transactional public void retry(UUID t, UUID user, UUID job) {
    if (!repo.retry(t, job)) throw ApiException.conflict("NOT_RETRYABLE", "Only a job that failed can be retried");
    audit.record(AuditEvent.tenantUser(t, user, "PRINT_JOB_RETRIED", "print_job", job, Map.of()));
  }

  @Override @Transactional public List<AgentJob> poll(String token) {
    var a = auth(token); var now = clock.instant();
    repo.touch(a.id(), now);
    return repo.claim(a.id(), BATCH, MAX_ATTEMPTS, now.minus(STALE_CLAIM), now);
  }
  @Override @Transactional public void result(String token, UUID job, JobResult r) {
    var a = auth(token);
    if (!repo.complete(a.id(), job, Boolean.TRUE.equals(r.ok()), r.error(), MAX_ATTEMPTS, clock.instant())) throw ApiException.conflict("JOB_NOT_CLAIMED", "This job is not waiting for a result from this agent");
  }
}
