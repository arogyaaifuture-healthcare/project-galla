package app.galla.accounting;

import app.galla.accounting.AccountingDtos.*;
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
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Accounting reports and files. Owners and accountants download; managers can look; nobody else. */
@RestController @RequestMapping("/api/v1/accounting")
class AccountingController {
  private static final String READ = "hasAnyRole('OWNER','MANAGER','ACCOUNTANT')", ACCT = "hasAnyRole('OWNER','ACCOUNTANT')";
  private final AccountingService svc;
  AccountingController(AccountingService svc) { this.svc = svc; }
  private static UUID t() { return CurrentUser.get().tenantId(); }
  private static UUID u() { return CurrentUser.get().userId(); }
  private static ResponseEntity<String> file(String body, String name, MediaType type) {
    return ResponseEntity.ok().contentType(type).header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name, StandardCharsets.UTF_8).build().toString()).body(body);
  }
  private static final MediaType CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

  @PreAuthorize(READ) @GetMapping("/sales-register")
  List<RegisterRow> register(@RequestParam UUID outletId, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) { return svc.register(t(), outletId, from, to); }
  @PreAuthorize(READ) @GetMapping("/gst-summary")
  GstSummary gst(@RequestParam UUID outletId, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) { return svc.gstSummary(t(), outletId, from, to); }
  @PreAuthorize(READ) @GetMapping("/credit-notes")
  List<CreditNoteRow> creditNotes(@RequestParam UUID outletId, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) { return svc.creditNotes(t(), outletId, from, to); }
  @PreAuthorize(READ) @GetMapping("/payments")
  Settlement payments(@RequestParam UUID outletId, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) { return svc.settlement(t(), outletId, from, to); }

  /** kind: register, gst, credit-notes or payments. */
  @PreAuthorize(ACCT) @GetMapping("/export/{kind}.csv")
  ResponseEntity<String> csv(@PathVariable String kind, @RequestParam UUID outletId, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
    return file(svc.csv(t(), u(), outletId, kind, from, to), "galla-" + kind + "-" + from + "-to-" + to + ".csv", CSV);
  }
  @PreAuthorize(ACCT) @GetMapping("/export/tally.xml")
  ResponseEntity<String> tally(@RequestParam UUID outletId, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
    return file(svc.tally(t(), u(), outletId, from, to), "galla-tally-" + from + "-to-" + to + ".xml", MediaType.APPLICATION_XML);
  }

  @PreAuthorize(READ) @GetMapping("/settings") Settings settings() { return svc.settings(t()); }
  @RequiresActiveSubscription @PreAuthorize(ACCT) @PutMapping("/settings") Settings save(@Valid @RequestBody SettingsIn in) { return svc.saveSettings(t(), u(), in); }
}
