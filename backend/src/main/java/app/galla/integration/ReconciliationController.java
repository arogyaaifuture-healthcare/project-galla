package app.galla.integration;
import app.galla.integration.ReconDtos.*;
import app.galla.security.CurrentUser;
import app.galla.subscription.RequiresActiveSubscription;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** S37 "Reconciliation": owner and manager only (plan permission table). */
@RestController @RequestMapping("/api/v1/integrations")
public class ReconciliationController {
  private final ReconciliationService svc;
  public ReconciliationController(ReconciliationService svc) { this.svc = svc; }

  @RequiresActiveSubscription @PatchMapping("/orders/{id}/settlement") @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
  SettlementView settle(@PathVariable UUID id, @Valid @RequestBody SettlementIn in) { var c = CurrentUser.get(); return svc.settle(c.tenantId(), c.userId(), id, in); }
  @GetMapping("/payouts") @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
  List<PayoutView> payouts(@RequestParam UUID accountId) { return svc.payouts(CurrentUser.get().tenantId(), accountId); }
  @RequiresActiveSubscription @PostMapping("/payouts") @PreAuthorize("hasAnyRole('OWNER','MANAGER')") @ResponseStatus(HttpStatus.CREATED)
  PayoutView addPayout(@Valid @RequestBody PayoutIn in) { var c = CurrentUser.get(); return svc.addPayout(c.tenantId(), c.userId(), in); }
  @GetMapping("/reconciliation") @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
  Report report(@RequestParam UUID accountId, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
    return svc.report(CurrentUser.get().tenantId(), accountId, from, to);
  }
  @GetMapping("/reconciliation/csv") @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
  ResponseEntity<byte[]> csv(@RequestParam UUID accountId, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
    var body = svc.csv(CurrentUser.get().tenantId(), accountId, from, to).getBytes(StandardCharsets.UTF_8);
    return ResponseEntity.ok().contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
        .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("galla-online-reconciliation-" + from + "-to-" + to + ".csv").build().toString()).body(body);
  }
}
