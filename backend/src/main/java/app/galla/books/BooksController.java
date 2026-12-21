package app.galla.books;

import app.galla.books.BooksDtos.*;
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

/** The books: owners, managers and accountants look and add expenses; only owners and accountants cancel one. */
@RestController @RequestMapping("/api/v1/books")
class BooksController {
  private static final String READ = "hasAnyRole('OWNER','MANAGER','ACCOUNTANT')", ACCT = "hasAnyRole('OWNER','ACCOUNTANT')";
  private final BooksService svc;
  BooksController(BooksService svc) { this.svc = svc; }
  private static UUID t() { return CurrentUser.get().tenantId(); }
  private static UUID u() { return CurrentUser.get().userId(); }

  @RequiresActiveSubscription @PreAuthorize(READ) @PostMapping("/expenses") ExpenseView add(@Valid @RequestBody ExpenseIn in) { return svc.addExpense(t(), u(), in); }
  @PreAuthorize(READ) @GetMapping("/expenses") List<ExpenseView> expenses(@RequestParam UUID outletId, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) { return svc.expenses(t(), outletId, from, to); }
  @RequiresActiveSubscription @PreAuthorize(ACCT) @PostMapping("/expenses/{id}/void") ExpenseView cancel(@PathVariable UUID id, @Valid @RequestBody VoidIn in) { return svc.voidExpense(t(), u(), id, in.reason()); }
  @PreAuthorize(READ) @GetMapping("/day-book") DayBook dayBook(@RequestParam UUID outletId, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) { return svc.dayBook(t(), outletId, from, to); }
  @PreAuthorize(READ) @GetMapping("/profit-loss") ProfitLoss profitLoss(@RequestParam UUID outletId, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) { return svc.profitLoss(t(), outletId, from, to); }
  @PreAuthorize(READ) @GetMapping("/cash-book") CashBook cashBook(@RequestParam UUID outletId, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) { return svc.cashBook(t(), outletId, from, to); }
  @PreAuthorize(READ) @GetMapping("/dues") Dues dues(@RequestParam UUID outletId) { return svc.dues(t(), outletId); }
  @PreAuthorize(READ) @GetMapping("/gst-position") GstPosition gstPosition(@RequestParam UUID outletId, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) { return svc.gstPosition(t(), outletId, from, to); }
  @PreAuthorize(READ) @GetMapping("/checks") Checks checks(@RequestParam UUID outletId, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) { return svc.checks(t(), outletId, from, to); }
  @PreAuthorize(ACCT) @GetMapping("/tally-expenses.xml") ResponseEntity<String> tallyExpenses(@RequestParam UUID outletId, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
    return ResponseEntity.ok().contentType(MediaType.APPLICATION_XML)
        .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("galla-tally-expenses-" + from + "-to-" + to + ".xml", StandardCharsets.UTF_8).build().toString())
        .body(svc.tallyExpenses(t(), u(), outletId, from, to));
  }
  @PreAuthorize(ACCT) @GetMapping("/ca-pack.zip") ResponseEntity<byte[]> caPack(@RequestParam UUID outletId, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
    return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/zip"))
        .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("galla-ca-pack-" + from + "-to-" + to + ".zip", StandardCharsets.UTF_8).build().toString())
        .body(svc.caPack(t(), u(), outletId, from, to));
  }
  @PreAuthorize(ACCT) @GetMapping("/{kind}.csv") ResponseEntity<String> csv(@PathVariable String kind, @RequestParam UUID outletId, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
    return ResponseEntity.ok().contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
        .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("galla-" + kind + "-" + from + "-to-" + to + ".csv", StandardCharsets.UTF_8).build().toString())
        .body(svc.csv(t(), u(), outletId, kind, from, to));
  }
}
